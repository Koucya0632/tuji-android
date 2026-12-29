package app.tuji.android

import android.app.Application
import app.tuji.android.core.auth.AuthService
import app.tuji.android.core.auth.GoogleCredentialBridge
import app.tuji.android.core.auth.SupabaseProvider
import app.tuji.android.core.design.signedImageCacheKeys
import app.tuji.android.core.network.ApiError
import app.tuji.android.core.network.CatalogRepository
import app.tuji.android.core.network.StudyRepository
import app.tuji.android.core.network.TujiApiClient
import app.tuji.android.core.study.ActiveAccount
import app.tuji.android.core.study.AnswerRejected
import app.tuji.android.core.study.AnswerSubmitting
import app.tuji.android.core.study.DurableAnswerWriter
import app.tuji.android.core.study.StudyAnswerOutbox
import app.tuji.android.onboarding.OnboardingStore
import app.tuji.android.study.AnswerDrainWorker
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import java.io.File
import io.github.jan.supabase.SupabaseClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The object graph, hand-wired.
 *
 * No DI framework, deliberately. iOS reached the same conclusion in ADR-0001:
 * what the app actually needs is narrow role seams a test can substitute, and
 * those are worth having whether or not a container exists. A container added
 * before the seams do is a container that hides their absence.
 */
class TujiApplication : Application(), SingletonImageLoader.Factory {

    /**
     * Application-lifetime, and `SupervisorJob` on purpose: the auth session
     * collector runs here, and a failure in one child must not take down the
     * scope that every other long-lived collector shares.
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val supabase: SupabaseClient by lazy {
        SupabaseProvider.create(
            context = this,
            supabaseUrl = BuildConfig.TUJI_SUPABASE_URL,
            supabaseAnonKey = BuildConfig.TUJI_SUPABASE_ANON_KEY,
        )
    }

    val auth: AuthService by lazy {
        AuthService(
            supabase = supabase,
            google = GoogleCredentialBridge(BuildConfig.TUJI_GOOGLE_WEB_CLIENT_ID),
            scope = appScope,
            owner = app.tuji.android.core.auth.StoredDeviceOwner(this),
            // The screens write these stores from the main thread.
            storesContext = Dispatchers.Main.immediate,
            // A lambda, not a list: these stores are built lazily and two of
            // them reach `auth` to get there. Reading them only once an account
            // has gone is what keeps that from being a cycle at construction.
            accountScopedStores = {
                listOf(
                    settingsStore, masteryStore, progressStore, checkInStore, cardsSourceStore, captureQueue,
                    wordInsightsStore, wordNotesStore, wordListsStore, studyReminders, assistantCaches.storyOffer,
                    // The pass on screen. What it has recorded is in a file per account and stays.
                    app.tuji.android.core.auth.AccountScopedStore { scenes.sessions.end() },
                )
            },
        )
    }

    /**
     * The client takes `auth` as its token source, which is the whole reason
     * `AccessTokenProvider` is a two-method interface rather than the auth
     * service itself: the transport can be stood up in a test without Supabase.
     */
    val api: TujiApiClient by lazy {
        TujiApiClient(baseUrl = BuildConfig.TUJI_BASE_URL, tokens = auth)
    }

    val analytics: app.tuji.android.core.network.AppAnalytics by lazy {
        app.tuji.android.core.network.AppAnalytics(api, appScope)
    }

    /** 罐頭點數: the catalog, the wallet, 打卡 and the capture's confirm all read one client. */
    val credits: app.tuji.android.core.network.CreditRepository by lazy {
        app.tuji.android.core.network.CreditRepository(api)
    }

    /** 點數明細. */
    val creditLedger: app.tuji.android.core.network.CreditLedgerRepository by lazy {
        app.tuji.android.core.network.CreditLedgerRepository(api)
    }

    /** 助手's four features, one client each. */
    val vocabulary: app.tuji.android.core.network.VocabularyRepository by lazy {
        app.tuji.android.core.network.VocabularyRepository(api)
    }
    val grammar: app.tuji.android.core.network.GrammarRepository by lazy {
        app.tuji.android.core.network.GrammarRepository(api)
    }
    val story: app.tuji.android.core.network.StoryRepository by lazy {
        app.tuji.android.core.network.StoryRepository(api)
    }
    val sceneWalk: app.tuji.android.core.network.SceneWalking by lazy {
        app.tuji.android.core.network.SceneWalkRepository(api)
    }
    val topicChat: app.tuji.android.core.network.TopicChatRepository by lazy {
        app.tuji.android.core.network.TopicChatRepository(api)
    }

    /** The transport. [catalog] is the store that holds what it fetched. */
    val catalogReading: CatalogRepository by lazy { CatalogRepository(api) }

    /** 永久會員 and 罐頭點數 packs through Google Play; the server grants. */
    val playBilling: app.tuji.android.billing.PlayBilling by lazy {
        val billing = app.tuji.android.core.network.BillingRepository(api)
        app.tuji.android.billing.PlayBilling(
            context = this,
            deliver = { productId, token -> app.tuji.android.billing.PlayDelivery.verify(billing, productId, token) },
            catalog = { credits.catalog() },
            currentUser = { (auth.session.value.state as? app.tuji.android.core.auth.AuthState.SignedIn)?.user?.id },
            scope = appScope,
            onDelivered = { invalidator.post(app.tuji.android.core.study.AppMutation.PurchaseDelivered) },
        )
    }

    /**
     * Where a write that other screens draw is reported — a view model's, the
     * capture queue's, Play's. The shell is the one reader; see
     * [app.tuji.android.core.study.AppMutation] for what each write refreshes.
     */
    val invalidator: app.tuji.android.core.study.Invalidator by lazy { app.tuji.android.core.study.Invalidator() }

    /** The catalogue, once, for 圖鑑 / 搜尋 / 聽句. */
    val catalog: app.tuji.android.atlas.CatalogStore by lazy {
        app.tuji.android.atlas.CatalogStore(catalogReading)
    }

    /** 個人詞表 in the live learning language — 我, 詞表 and 加入詞表 share it. */
    val wordListsStore: app.tuji.android.wordlists.WordListsStore by lazy {
        app.tuji.android.wordlists.WordListsStore(study, direction = { settingsStore.current.value.direction })
    }

    /** 個人筆記, read once per account — the word page and the review reveal share it. */
    val wordNotesStore: app.tuji.android.atlas.WordNotesStore by lazy {
        app.tuji.android.atlas.WordNotesStore(study)
    }

    /** 詞條延伸內容, per word, for the session. Dropped at sign-out: it is per tier. */
    val wordInsightsStore: app.tuji.android.atlas.WordInsightsStore by lazy {
        app.tuji.android.atlas.WordInsightsStore(catalogReading)
    }

    /**
     * Every word's score, once, for the four surfaces that badge it. See
     * [app.tuji.android.atlas.MasteryStore] for why it has no TTL.
     */
    val masteryStore: app.tuji.android.atlas.MasteryStore by lazy {
        app.tuji.android.atlas.MasteryStore(study)
    }

    /** 最近搜尋 — this device's, never the account's. */
    val recentSearches: app.tuji.android.atlas.RecentSearchStore by lazy {
        app.tuji.android.atlas.RecentSearchStore(this)
    }

    /** The streak, the heatmap and the per-theme rows, for 我的 and 主題. */
    val progressStore: app.tuji.android.account.ProgressStore by lazy {
        app.tuji.android.account.ProgressStore(study)
    }

    /** 打卡: the catalog, the wallet and the calendar — 今日's chip, its sheet, and the study finish screens. */
    val checkInStore: app.tuji.android.account.CheckInStore by lazy {
        app.tuji.android.account.CheckInStore(
            loadCatalog = credits::catalog,
            loadWallet = credits::wallet,
            checkIn = { credits.claim(monthly = false) },
            // Per learning direction, like the streak beside it; read at call time.
            loadCalendar = { month -> study.studyCalendar(settingsStore.current.value.direction, month) },
        )
    }

    /**
     * 書籤 and 已收進 — the two shelves in 圖鑑 that are not the dictionary.
     *
     * Its own scope for the same reason [settingsStore] has one: a bookmark is
     * tapped and the screen is left in the same second, and a scope that dies
     * with the composition would drop the write.
     */
    val cardsSourceStore: app.tuji.android.atlas.CardsSourceStore by lazy {
        app.tuji.android.atlas.CardsSourceStore(
            remote = study,
            scope = kotlinx.coroutines.CoroutineScope(
                kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate,
            ),
        )
    }

    /**
     * 生成佇列 — the durable tail of 拍照做卡.
     *
     * Application-lifetime on purpose, and not a `ViewModel`: the whole point
     * is that the work outlives the screen that started it. Its scope is the
     * app's, so a job survives the capture page being popped, and the journal
     * carries it across an app kill.
     */
    /**
     * 每日學習提醒. Application-lifetime, like the queue below: the restore
     * receiver reaches it after a reboot, with no screen in sight.
     */
    val studyReminders: app.tuji.android.reminders.StudyReminders by lazy {
        app.tuji.android.reminders.StudyReminders(
            scheduler = app.tuji.android.reminders.AlarmReminderScheduler(this),
            prefs = getSharedPreferences("study-reminders", MODE_PRIVATE),
        )
    }

    val captureQueue: app.tuji.android.capture.AtlasCaptureQueue by lazy {
        app.tuji.android.capture.AtlasCaptureQueue(
            authoring = atlas,
            journal = app.tuji.android.capture.FileCaptureJobJournal(this),
            scope = appScope,
            // Queued until the shell reads it, so a capture finishing while no
            // screen is up still reaches 圖鑑 when one is.
            onCompleted = { invalidator.post(app.tuji.android.core.study.AppMutation.CaptureCompleted) },
            credits = app.tuji.android.capture.LiveCreditCardConfirming(credits),
        )
    }

    /**
     * The account's settings.
     *
     * Given the **application** scope, not a composition's: the save is
     * debounced by 400ms, and a scope that dies with the screen would drop the
     * last change of anyone who taps and immediately leaves — which is most
     * people, most of the time.
     */
    val settingsStore: app.tuji.android.settings.SettingsStore by lazy {
        app.tuji.android.settings.SettingsStore(
            remote = study,
            local = onboarding,
            scope = kotlinx.coroutines.CoroutineScope(
                kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate,
            ),
            // Read at each change, not captured: the store outlives sign-in.
            signedIn = { auth.session.value.state is app.tuji.android.core.auth.AuthState.SignedIn },
        )
    }

    /** Which language, and whether the intro has been seen. See the class doc
     *  for why the direction is local-only until the settings module lands. */
    val onboarding: OnboardingStore by lazy { OnboardingStore(this) }

    /** 助手's kept offers and 紀錄 lists, shared by its home and its pages. */
    val assistantCaches: app.tuji.android.assistant.AssistantCaches by lazy {
        app.tuji.android.assistant.AssistantCaches(getSharedPreferences("assistant", MODE_PRIVATE))
    }

    val vocabularyJournal: app.tuji.android.assistant.VocabularyJournaling by lazy {
        app.tuji.android.assistant.PreferencesJournal(
            getSharedPreferences("assistant", MODE_PRIVATE),
            "vocabulary.pending.v1",
            app.tuji.android.core.model.VocabularyInput.serializer(),
        ) { it.requestId }
    }

    val grammarJournal: app.tuji.android.assistant.GrammarJournaling by lazy {
        app.tuji.android.assistant.PreferencesJournal(
            getSharedPreferences("assistant", MODE_PRIVATE),
            "grammar.pending.v1",
            app.tuji.android.core.model.GrammarInput.serializer(),
        ) { it.requestId }
    }

    val topicChatPreferences: app.tuji.android.assistant.TopicChatPreferences by lazy {
        app.tuji.android.assistant.SharedTopicChatPreferences(getSharedPreferences("assistant", MODE_PRIVATE))
    }

    val grammarProgress: app.tuji.android.assistant.GrammarProgressStoring by lazy {
        app.tuji.android.assistant.PreferencesGrammarProgress(getSharedPreferences("assistant", MODE_PRIVATE))
    }

    val study: StudyRepository by lazy { StudyRepository(api) }

    /** 跟著 Moira 去旅遊: the map, and a 景點's study queue. */
    val travel: app.tuji.android.core.network.TravelRepository by lazy {
        app.tuji.android.core.network.TravelRepository(api)
    }

    /** The travel map for the live languages. Public, so not dropped at sign-out. */
    val travelStore: app.tuji.android.travel.TravelStore by lazy {
        app.tuji.android.travel.TravelStore(travel)
    }

    /** 物見 — reading, saving, reporting and the 封鎖 list, all one client. */
    val atlas: app.tuji.android.core.network.AtlasRepository by lazy {
        app.tuji.android.core.network.AtlasRepository(api)
    }

    /** One player for the process: its clip cache and its MediaPlayer are both
     *  things there should be exactly one of. */
    val clipPlayer: app.tuji.android.study.ClipPlayer by lazy {
        app.tuji.android.study.ClipPlayer(this)
    }

    /** The system voice, for a pronunciation button whose word has no clip. */
    val speech: app.tuji.android.study.TtsSpeaker by lazy {
        app.tuji.android.study.TtsSpeaker(this)
    }

    /** 場面練習: the 場面 (bundled and downloaded), this device's progress, and the clip player. */
    val scenes: app.tuji.android.scenes.Scenes by lazy {
        app.tuji.android.scenes.Scenes(
            context = this,
            speech = lazy { speech },
            remote = app.tuji.android.scenes.LiveSceneRemote(
                index = { api.get(app.tuji.android.core.network.Endpoint.Scenes) },
                drafts = if (BuildConfig.DEBUG) ({ api.get(app.tuji.android.core.network.Endpoint.SceneDrafts) }) else null,
                unmetered = { connectivity.unmeteredNetwork()?.let { network -> { url: java.net.URL -> network.openConnection(url) } } },
            ),
            network = object : app.tuji.android.core.scenes.SceneNetwork {
                override val online: Boolean get() = connectivity.online.value != false
                override val allowsAutoDownload: Boolean get() = connectivity.unmetered.value
            },
            // A debug build talks to the production server, and practising on it is not somebody using the app.
            report = { id, milestone ->
                if (BuildConfig.DEBUG) {
                    android.util.Log.d("analytics", "suppressed scene practice $milestone ${id.raw}")
                } else {
                    analytics.scenePractice(id.raw, completed = milestone == app.tuji.android.core.scenes.ScenePracticeSession.Milestone.Completed)
                }
            },
        )
    }

    /** Google Play's in-app updates: the lookup, and the install. */
    val playUpdates: app.tuji.android.update.PlayAppUpdates by lazy {
        app.tuji.android.update.PlayAppUpdates(this)
    }

    /** 有新版本可用 — per install, so not among the stores sign-out clears. */
    val appUpdates: app.tuji.android.update.AppUpdateStore by lazy {
        app.tuji.android.update.AppUpdateStore(
            installedVersionCode = BuildConfig.VERSION_CODE,
            lookup = playUpdates,
            memory = app.tuji.android.update.PrefsAppUpdateMemory(getSharedPreferences("app-update", MODE_PRIVATE)),
        )
    }

    /** Whether the device is online, for the banner at the top of every screen. */
    val connectivity: app.tuji.android.ConnectivityMonitor by lazy {
        app.tuji.android.ConnectivityMonitor(this)
    }

    /**
     * The network primitive, as the shape `core:study` asks for.
     *
     * The adapter is one line and it is the whole reason the durability rules
     * live in a pure-JVM module: nothing there knows what HTTP is.
     */
    val answerSubmitting: AnswerSubmitting by lazy {
        AnswerSubmitting { payload ->
            try {
                study.submitAnswer(payload)
            } catch (e: ApiError.Http) {
                // The verdict belongs to `core:study`; the status is only known here.
                if (AnswerRejected.isPermanent(e.status)) throw AnswerRejected(e.status, e) else throw e
            }
        }
    }

    /**
     * Parked answers, on disk, tagged with whoever was signed in.
     *
     * `filesDir` rather than the cache directory: the system deletes a cache
     * under pressure, and these are ratings the user cannot re-enter.
     */
    val answerOutbox: StudyAnswerOutbox by lazy {
        StudyAnswerOutbox(
            file = File(filesDir, "study-answer-outbox.json"),
            account = ActiveAccount { auth.session.value.signedInUser?.id },
        )
    }

    /** Retries a few times, then parks. Never throws — parking is the fallback. */
    val answerWriter: DurableAnswerWriter by lazy {
        DurableAnswerWriter(submit = answerSubmitting, outbox = answerOutbox)
    }

    /**
     * Coil's one loader, with Coil's defaults and a single addition: a signed
     * private-bucket URL is cached by the object it names, not by a signature
     * that changes on every response. See [signedImageCacheKeys].
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { signedImageCacheKeys() }
            .build()

    override fun onCreate() {
        super.onCreate()
        // Anything parked by a previous run goes out as soon as there is a
        // network, whether or not the user opens 複習 again.
        AnswerDrainWorker.enqueue(this)
        // The 場面 folder is read as the library is made: here, not on the
        // first screen that shows a 場面.
        appScope.launch { scenes }
    }
}

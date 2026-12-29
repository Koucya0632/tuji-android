package app.tuji.android.core.network

import app.tuji.android.core.model.LearningDirection
import app.tuji.android.core.model.StudyMode

/**
 * Every route the app can call, and the facts about each one.
 *
 * iOS has 119 cases here. This is M0's slice; the rest arrive with the
 * milestone that needs them, so an endpoint never exists before something
 * reads it.
 *
 * Deliberately **not** `sealed`. iOS spells this as an enum because Swift needs
 * one to `switch` a case onto its descriptor; here each case carries its own
 * descriptor, so nothing ever matches exhaustively over the set and sealing buys
 * no compile-time check. What it does buy is a transport that cannot be tested
 * against an access policy no shipped route uses yet — and the optional-auth
 * case is precisely the one iOS got wrong.
 */
interface Endpoint {
    val descriptor: EndpointDescriptor

    /** Anonymous usage events; never attach an account token. */
    data object Events : Endpoint {
        override val descriptor = EndpointDescriptor(
            path = "/api/events",
            policy = EndpointPolicy.PublicFresh,
        )
    }

    /**
     * The catalogue for one UI language and one learning direction.
     *
     * `catalogueImages`: a few words are studied by a text cue, and without it
     * the server sends that cue, a picture of text, where 圖鑑 wants the photo.
     */
    data class Words(val lang: String, val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/words",
            query = listOf("lang" to lang, "learning" to learning.wire, "catalogueImages" to "1"),
            policy = EndpointPolicy.PublicFresh,
        )
    }

    /**
     * 搜尋, for the matches a local list cannot see: 別名 and full definitions
     * live in tables the client never downloads.
     *
     * **`learning` is identity, not a hint.** The response is cached by URL, and
     * leaving the direction out gave both directions one entry — iOS could
     * switch 學習語言, repeat a search, and be served the other language's rows
     * out of its own cache. The server makes the same argument from its side:
     * with the parameter present it need not read the caller's settings, and
     * the edge is allowed to cache at all.
     */
    data class Search(val q: String, val lang: String, val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/search",
            query = listOf("q" to q, "lang" to lang, "learning" to learning.wire),
            policy = EndpointPolicy.PublicFresh,
        )
    }

    data class Word(val id: String, val lang: String, val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/words/$id",
            query = listOf("lang" to lang, "learning" to learning.wire),
            policy = EndpointPolicy.PublicFresh,
        )
    }

    /**
     * 詞條延伸內容. Private and fresh: what it holds depends on the caller's
     * membership. The word itself stays edge-cached; only this slice is
     * per-caller.
     */
    data class WordInsights(val id: String, val lang: String, val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/words/$id/insights",
            query = listOf("lang" to lang, "learning" to learning.wire),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * The day's counts, without the cards.
     *
     * A separate route from [StudyQueue] even though that one returns `stats`
     * too: 今日 needs the numbers on every appearance and a queue only when the
     * user actually starts a session. Reading them off a queue fetch would
     * mean drawing twenty cards, with their images, to print a 3.
     */
    data class StudyStats(val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/study/stats",
            query = listOf("learning" to learning.wire),
            policy = EndpointPolicy.PrivateServerCached,
        )
    }

    /**
     * Every word this account has a score for, in one call.
     *
     * `PrivateFresh`, not server-cached: the map is what 圖鑑 and 單字詳情 draw
     * their badges from, and a cached one would show yesterday's tier for the
     * word the user answered thirty seconds ago — on the screen they opened to
     * check exactly that.
     *
     * `learning` because the two decks score separately: the same word id can
     * hold one score as 中→日 and another as 中→英.
     */
    data class UsersMastery(val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/mastery",
            query = listOf("learning" to learning.wire),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * The streak, the 42-cell heatmap and the per-theme seen/total rows.
     *
     * `PrivateServerCached` rather than fresh, unlike [UsersMastery]: these
     * numbers move on their own — the streak turns over at midnight and the
     * heatmap gains a day — so the server's own short cache is the right place
     * to answer from, and the client re-asks on appearance rather than holding
     * a copy that ages silently.
     */
    data class UsersProgress(val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/progress",
            query = listOf("learning" to learning.wire),
            policy = EndpointPolicy.PrivateServerCached,
        )
    }

    /**
     * One month of the 打卡 calendar; [month] is YYYY-MM, null for the
     * server's current month. Fresh: a claim decision is made from it, and the
     * server already caches the query behind the tag study/answer busts.
     */
    data class UsersStudyCalendar(val learning: LearningDirection, val month: String?) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/study-calendar",
            query = listOf("learning" to learning.wire) + listOfNotNull(month?.let { "month" to it }),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** The account's settings. Read on launch, written on every change. */
    data object UserSettingsRead : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/settings",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * The same path as [UserSettingsRead]; the verb is the caller's, which is
     * how every other write in this file is spelled.
     */
    data object UserSettingsWrite : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/settings",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * 清除學習進度 — mastery and answer history, keeping bookmarks, settings and
     * 自製圖鑑. `DELETE`, and the copy on the screen has to name what survives:
     * a user who reads "clear progress" and loses their photographs will not
     * come back.
     */
    data object ClearProgress : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/progress",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * 個人詞表 in one learning language: GET lists them, POST creates one.
     * [word] asks the server to mark which lists already hold that word.
     *
     * Every 詞表 route is private and fresh: a word added a moment ago must be
     * in the very next read and the very next session.
     */
    data class UsersWordLists(val learning: LearningDirection, val word: String? = null) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/word-lists",
            query = listOf("learning" to learning.wire) + listOfNotNull(word?.let { "word" to it }),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** One 詞表: GET reads it, PATCH renames it, DELETE removes it. */
    data class UsersWordList(val id: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/word-lists/$id",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** Adding a word to a 詞表, or taking it out. */
    data class UsersWordListWords(val id: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/word-lists/$id/words",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** The lists' order — which also decides which stay usable after a downgrade. */
    data class UsersWordListOrder(val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/word-lists/order",
            query = listOf("learning" to learning.wire),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * A study queue drawn from one 詞表. `list` replaces the theme filter — a
     * list is its own selection — and it is never served from a cache built for
     * 今日's queue.
     */
    data class StudyWordListQueue(
        val listId: String,
        val mode: StudyMode,
        val limit: Int,
        val lang: String,
        val learning: LearningDirection,
    ) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/study/queue",
            query = listOf(
                "mode" to mode.wire,
                "limit" to limit.toString(),
                "new" to limit.toString(),
                "list" to listId,
                "lang" to lang,
                "learning" to learning.wire,
            ),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** 個人筆記 — every note this account has written, in one read. */
    data object UsersWordNotes : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/word-notes",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** One word's note: POST writes it, DELETE removes it. */
    data class UsersWordNote(val wordId: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/word-notes/$wordId",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * 書籤 — read, and written on the same path with a different verb.
     *
     * Not scoped by learning direction, deliberately, because the server's list
     * is not: marking a word in 中文→日文 and finding the mark gone after a
     * switch would read as the app forgetting.
     */
    data object UsersFavorites : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/favorites",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** 我做的 — this account's own 自製圖鑑 cards, shaped as catalogue words. */
    data class UsersCustomWords(val lang: String, val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/custom-words",
            query = listOf("lang" to lang, "learning" to learning.wire),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * One 自製圖鑑 card in full, in the same shape as `/api/words/{id}`.
     *
     * **Slow on purpose.** This route is where a card that was never finished
     * gets finished: it re-runs the AI enrichment inline when the row is thin,
     * and the server allows itself 60 seconds for it. A normal timeout here
     * turns 「第一次打開一張剛拍的卡」 into a failure the user is told to retry,
     * which is the one case that cannot succeed faster the second time.
     */
    data class AtlasItemDetail(val itemId: String, val lang: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/items/$itemId/detail",
            query = listOf("lang" to lang),
            policy = EndpointPolicy.PrivateFreshSlow,
        )
    }

    /** 已收進 — 物見 items this account saved, shaped as catalogue words. */
    data class UsersSavedWords(val lang: String, val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/saved-words",
            query = listOf("lang" to lang, "learning" to learning.wire),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** 刪除帳號. Sent as a POST — that is the verb the server route has. */
    data object DeleteAccount : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/delete-account",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    // MARK: 物見（wire 上叫 public/community）

    /**
     * The 物見 feed.
     *
     * `PublicCached` on purpose: these routes are anonymous and share one CDN
     * cache. That is also why 封鎖 filters on the client — see `BlockList`.
     */
    data class AtlasFeed(val limit: Int) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public",
            query = listOf("limit" to limit.toString()),
            policy = EndpointPolicy.PublicCached,
        )
    }

    data class AtlasItem(val slug: String, val lang: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/$slug",
            query = listOf("lang" to lang),
            policy = EndpointPolicy.PublicCached,
        )
    }

    data class AtlasAuthorPage(val handle: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/authors/$handle",
            policy = EndpointPolicy.PublicCached,
        )
    }

    /**
     * Published collections.
     *
     * `lang` is required — the backend 400s without it — because the feed is
     * scoped to the direction the user is learning.
     */
    data class AtlasCollections(val lang: String, val limit: Int) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/collections",
            query = listOf("lang" to lang, "limit" to limit.toString()),
            policy = EndpointPolicy.PublicCached,
        )
    }

    /**
     * 物見搜尋 — 合集 by title or author, and words by spelling or 中文.
     *
     * `lang` is required for the same reason as [AtlasCollections]; public and
     * cached because nothing in it is about the reader.
     */
    data class AtlasSearch(val q: String, val lang: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/search",
            query = listOf("q" to q, "lang" to lang),
            policy = EndpointPolicy.PublicCached,
        )
    }

    /**
     * One collection, opened.
     *
     * **Fresh with optional auth, not public-cached.** The payload's `access`
     * is about the reader — saved, unlocked, how much is already in their
     * queue — and an anonymous cached request answered it for nobody: a user
     * who had saved a collection opened it and found it locked. iOS's policy
     * for the same route.
     */
    data class AtlasCollection(val slug: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/collections/$slug",
            policy = EndpointPolicy.PublicFreshOptionalAuth,
        )
    }

    /** The collections this account saved, scoped like the feed to one learning language. */
    data class AtlasSavedCollections(val lang: String, val limit: Int) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/collections/saved",
            query = listOf("lang" to lang, "limit" to limit.toString()),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** 收藏 a collection: GET reads the state, POST saves, DELETE unsaves. */
    data class AtlasCollectionSave(val slug: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/collections/$slug/save",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** 全部加入學習 — every not-yet-studied item of a saved collection. */
    data class AtlasCollectionLearn(val slug: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/collections/$slug/learn",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    data class AtlasSave(val slug: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/$slug/save",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    data class AtlasItemReport(val slug: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/$slug/report",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    data class AtlasCollectionReport(val slug: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/collections/$slug/report",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    data class AtlasAuthorReport(val handle: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/public/authors/$handle/report",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    // MARK: 自製圖鑑（拍照 → 辨識 → 確認 → 發布）

    /** Make the study cards for a confirmed item. */
    data class AtlasCards(val itemId: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/items/$itemId/cards",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * Put a finished item on 物見.
     *
     * A separate, explicit step — confirming a capture makes a private card and
     * nothing more. Publishing someone's own photograph to a public feed is a
     * decision, not a side effect of naming it.
     */
    data class AtlasPublish(val itemId: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/items/$itemId/publish",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** 取消公開. Reversible by design — the item and its SRS history stay. */
    data class AtlasWithdraw(val itemId: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/items/$itemId/withdraw",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * A Google Play purchase handed to the server, which asks Google about the
     * token, grants it, and only then acknowledges or consumes it. Android's
     * `/api/billing/verify`.
     */
    data object PlayPurchaseVerify : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/billing/play/verify",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** Tier, limits and usage. The server re-checks on every write; this is a mirror. */
    data object Entitlement : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/entitlement",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * 編輯個人資料: 暱稱, 簽名 and 頭像 in one multipart write. Slow on purpose —
     * a new photo is processed and put through image moderation inside the
     * same request.
     */
    data object UsersProfile : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/profile",
            policy = EndpointPolicy.PrivateFreshSlow,
        )
    }

    /** The account's own 合集: GET lists them, POST creates one. */
    data object OwnCollections : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/collections",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** One own 合集: GET to edit, PATCH its words, DELETE it. */
    data class OwnCollection(val id: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/collections/$id",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** The collection's avatar: an upload and an image check in one request. */
    data class OwnCollectionAvatar(val id: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/collections/$id/avatar",
            policy = EndpointPolicy.PrivateFreshSlow,
        )
    }

    data class OwnCollectionItems(val id: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/collections/$id/items",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    data class OwnCollectionItem(val id: String, val itemId: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/collections/$id/items/$itemId",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    data class OwnCollectionPublish(val id: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/collections/$id/publish",
            policy = EndpointPolicy.PrivateFreshSlow,
        )
    }

    data class OwnCollectionWithdraw(val id: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/collections/$id/withdraw",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** The account's confirmed cards in one language, for 加入項目. */
    data class OwnCollectionCandidates(val lang: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/collections/candidates",
            query = listOf("lang" to lang),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** Every photo and card this account made, for 圖鑑管理. */
    data class AtlasSync(val limit: Int = 500) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/sync",
            query = listOf("limit" to "$limit"),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** One photo, for deleting it — its card and study history go with it. */
    data class AtlasImage(val imageId: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/images/$imageId",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** 取消公開: off 物見, card and savers' progress kept. */
    data class AtlasItemWithdraw(val itemId: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/items/$itemId/withdraw",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** A card's 景點: PUT `{spotId, shared}` tags it, DELETE takes the tag off. */
    data class AtlasItemSpot(val itemId: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/atlas/items/$itemId/spot",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** 我's 需要加強: the reviewed words with the lowest mastery. */
    data class UsersTopWords(val type: String, val limit: Int) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/top-words",
            query = listOf("type" to type, "limit" to "$limit"),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** Who the signed-in user is. */
    data object Me : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/me",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** The account's 封鎖 list. Server-stored, client-applied. */
    data object Blocks : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/blocks",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** One entry on it, for 解除封鎖. */
    data class Block(val handle: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/blocks/$handle",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    data class Categories(val lang: String, val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/categories",
            query = listOf("lang" to lang, "learning" to learning.wire),
            policy = EndpointPolicy.PublicFresh,
        )
    }

    /**
     * 跟著 Moira 去旅遊: destinations, their maps and 景點. Public and the same
     * for everyone, so it caches like the catalogue. Empty unless learning 日文.
     */
    /**
     * The published 場面: which revision of each to show and where its files
     * are. The same for everyone, so it caches at the edge; the server says for
     * how long.
     */
    data object Scenes : Endpoint {
        override val descriptor = EndpointDescriptor(path = "/api/scenes", policy = EndpointPolicy.PublicCached)
    }

    /** The draft 場面 the signed-in author may see. Debug builds only ask. */
    data object SceneDrafts : Endpoint {
        override val descriptor = EndpointDescriptor(path = "/api/scenes/draft", policy = EndpointPolicy.PrivateFresh)
    }

    data class Travel(val lang: String, val learning: LearningDirection) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/travel",
            query = listOf("lang" to lang, "learning" to learning.wire),
            policy = EndpointPolicy.PublicCached,
        )
    }

    /**
     * 「大家拍的」 at one 景點: 物見 cards their owners shared there. The same
     * answer for everyone — the client hides its own and blocked authors.
     */
    data class TravelSpotPhotos(val spotId: String) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/travel/spots/$spotId/photos",
            policy = EndpointPolicy.PublicCached,
        )
    }

    /**
     * A study queue drawn from one 景點. `spot` replaces the theme filter, as
     * `list` does: the spot's words are the whole selection.
     */
    data class StudySpotQueue(
        val spotId: String,
        val mode: StudyMode,
        val limit: Int,
        val lang: String,
        val learning: LearningDirection,
    ) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/study/queue",
            query = listOf(
                "mode" to mode.wire,
                "limit" to limit.toString(),
                "new" to limit.toString(),
                "spot" to spotId,
                "lang" to lang,
                "learning" to learning.wire,
            ),
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * A study session's cards.
     *
     * `lang` and `learning` are the **live** UI language and direction, not the
     * debounced server settings: a queue built seconds after a switch would
     * otherwise come from the language the user just left.
     */
    data class StudyQueue(
        val mode: StudyMode,
        val limit: Int,
        val new: Int,
        val categories: List<String>,
        val lang: String,
        val learning: LearningDirection,
    ) : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/study/queue",
            query = listOf(
                "mode" to mode.wire,
                "limit" to limit.toString(),
                "new" to new.toString(),
                // Comma-separated category ids; empty = no filter (study all).
                // The backend strips empty / "all" sentinels for us.
                "category" to categories.joinToString(","),
                "lang" to lang,
                "learning" to learning.wire,
            ),
            policy = EndpointPolicy.PrivateServerCached,
        )
    }

    /**
     * One SRS answer. `PrivateFresh`: it is a write, and there is nothing to
     * cache about it.
     */
    data object StudyAnswer : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/study/answer",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** 意見收集 from 設定. A write, so nothing to cache. */
    data object UsersFeedback : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/users/feedback",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /** A 報錯 filed from inside a study session. A write, so nothing to cache. */
    data object StudyReports : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/study/reports",
            policy = EndpointPolicy.PrivateFresh,
        )
    }

    /**
     * Technically anonymous-friendly (returns null), but kept authed so a debug
     * button actually exercises the Bearer path. The backend tolerates either.
     */
    data object SmokeWhoami : Endpoint {
        override val descriptor get() = EndpointDescriptor(
            path = "/api/test_smoke/whoami",
            policy = EndpointPolicy.PrivateServerCached,
        )
    }

    /** Kept because logging wants exactly this one fact. */
    val path: String get() = descriptor.path
}

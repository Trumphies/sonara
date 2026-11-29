package com.sonara.app.data

import org.json.JSONArray
import org.json.JSONObject

object CommentsApi {

    private fun viewModelOf(item: JSONObject): JSONObject? {
        val thread = item.optJSONObject("commentThreadRenderer")
        val holder = thread?.optJSONObject("commentViewModel")
            ?: item.optJSONObject("commentViewModel")
            ?: return null
        holder.optJSONObject("commentViewModel")?.let { return it }
        return holder.takeIf { it.has("commentKey") }
    }

    data class Comment(
        val commentId: String,
        val authorHandle: String,
        val avatarUrl: String?,
        val channelId: String?,
        val publishedTimeText: String,
        val text: String,
        val likeCountText: String?,
        val replyCountText: String?,
        val hearted: Boolean,
        val pinnedText: String?,
        val replyContinuationToken: String?,
    )

    data class CommentsPage(
        val comments: List<Comment>,
        val nextPageToken: String?,
        val commentsOff: Boolean,
    )


    private fun webContext(): JSONObject =
        JSONObject().apply {
            put(
                "client",
                JSONObject().apply {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20240111.09.00")
                    put("hl", "en")
                    put("gl", "US")
                },
            )
        }

    private fun nextBody(videoId: String): JSONObject =
        JSONObject().apply {
            put("context", webContext())
            put("videoId", videoId)
        }

    private fun continuationBody(token: String): JSONObject =
        JSONObject().apply {
            put("context", webContext())
            put("continuation", token)
        }

    fun commentsPanelToken(nextRoot: JSONObject): String? {
        val panels = nextRoot.optJSONArray("engagementPanels") ?: return null
        for (i in 0 until panels.length()) {
            val panel = panels.optJSONObject(i)
                ?.optJSONObject("engagementPanelSectionListRenderer")
                ?: continue
            if (panel.optString("panelIdentifier") !=
                "engagement-panel-comments-section"
            ) {
                continue
            }
            findTokenUnderContinuationItem(panel)?.let { return it }
            return findTokenAnywhere(panel)
        }
        return null
    }

    private fun findTokenUnderContinuationItem(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                if (node.has("continuationItemRenderer")) {
                    findTokenAnywhere(node.optJSONObject("continuationItemRenderer"))
                        ?.let { return it }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    findTokenUnderContinuationItem(node.get(keys.next()))
                        ?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findTokenUnderContinuationItem(node.get(i))?.let { return it }
                }
            }
        }
        return null
    }

    private fun findTokenAnywhere(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                val cmd = node.optJSONObject("continuationEndpoint")
                    ?.optJSONObject("continuationCommand")
                val token = cmd?.optString("token", null)?.takeIf { it.isNotBlank() }
                if (token != null) return token
                val keys = node.keys()
                while (keys.hasNext()) {
                    findTokenAnywhere(node.get(keys.next()))?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findTokenAnywhere(node.get(i))?.let { return it }
                }
            }
        }
        return null
    }


    fun fetchComments(api: YoutubeMusicApi, videoId: String): Result<CommentsPage> {
        val first = fetchCommentsOnce(api, videoId)
        if (first.isSuccess) return first
        return fetchCommentsOnce(api, videoId)
    }

    private fun fetchCommentsOnce(
        api: YoutubeMusicApi,
        videoId: String,
    ): Result<CommentsPage> {
        val nextRoot = api.nextRaw(nextBody(videoId)).getOrElse { return Result.failure(it) }
        val token = commentsPanelToken(nextRoot)
            ?: return Result.success(CommentsPage(emptyList(), null, commentsOff = true))
        val pageRoot = api.nextRaw(continuationBody(token)).getOrElse { return Result.failure(it) }
        return runCatching { parseCommentsPage(pageRoot) }
            .map { it.copy(commentsOff = false) }
    }

    fun fetchMore(api: YoutubeMusicApi, continuationToken: String): Result<CommentsPage> {
        val root = api.nextRaw(continuationBody(continuationToken))
            .getOrElse { return Result.failure(it) }
        return runCatching { parseCommentsPage(root) }
    }

    fun fetchReplies(api: YoutubeMusicApi, threadToken: String): Result<CommentsPage> {
        val root = api.nextRaw(continuationBody(threadToken))
            .getOrElse { return Result.failure(it) }
        return runCatching { parseCommentsPage(root) }
    }


    private fun continuationItems(root: JSONObject): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        val endpoints = root.optJSONArray("onResponseReceivedEndpoints") ?: return out
        for (i in 0 until endpoints.length()) {
            val ep = endpoints.optJSONObject(i) ?: continue
            for (key in arrayOf("reloadContinuationItemsCommand", "appendContinuationItemsAction")) {
                val items = ep.optJSONObject(key)?.optJSONArray("continuationItems")
                    ?: continue
                for (j in 0 until items.length()) {
                    items.optJSONObject(j)?.let { out.add(it) }
                }
            }
        }
        return out
    }

    private fun runsText(textObj: JSONObject?): String? {
        if (textObj == null) return null
        val runs = textObj.optJSONArray("runs")
            ?: return textObj.optString("simpleText", null)?.takeIf { it.isNotBlank() }
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    private fun commentText(contentObj: JSONObject?): String? {
        if (contentObj == null) return null
        contentObj.optString("content", null)?.takeIf { it.isNotBlank() }?.let { return it }
        return runsText(contentObj)
    }

    fun parseCommentsPage(root: JSONObject): CommentsPage {
        val entities = HashMap<String, JSONObject>()
        val surfaces = HashMap<String, JSONObject>()
        val toolbarStates = HashMap<String, JSONObject>()
        val mutations = root.optJSONObject("frameworkUpdates")
            ?.optJSONObject("entityBatchUpdate")
            ?.optJSONArray("mutations")
        if (mutations != null) {
            for (i in 0 until mutations.length()) {
                val payload = mutations.optJSONObject(i)?.optJSONObject("payload")
                    ?: continue
                payload.optJSONObject("commentEntityPayload")?.let { entity ->
                    entity.optString("key", null)?.takeIf { it.isNotBlank() }?.let { key ->
                        entities[key] = entity
                    }
                }
                payload.optJSONObject("commentSurfaceEntityPayload")?.let { surface ->
                    surface.optString("key", null)?.takeIf { it.isNotBlank() }?.let { key ->
                        surfaces[key] = surface
                    }
                }
                payload.optJSONObject("engagementToolbarStateEntityPayload")?.let { state ->
                    state.optString("key", null)?.takeIf { it.isNotBlank() }?.let { key ->
                        toolbarStates[key] = state
                    }
                }
            }
        }

        val comments = ArrayList<Comment>()
        var nextPageToken: String? = null
        val items = continuationItems(root)
        for (item in items) {
            val trailing = item.optJSONObject("continuationItemRenderer")
            if (trailing != null) {
                findTokenAnywhere(trailing)?.let { nextPageToken = it }
                continue
            }
            if (item.has("commentsHeaderRenderer")) continue

            val thread = item.optJSONObject("commentThreadRenderer")
            val viewModel = viewModelOf(item) ?: continue
            val commentKey = viewModel.optString("commentKey", null)
                ?.takeIf { it.isNotBlank() } ?: continue
            val entity = entities[commentKey] ?: continue
            val props = entity.optJSONObject("properties") ?: continue
            val text = commentText(props.optJSONObject("content")) ?: continue
            val surface = surfaces[viewModel.optString("commentSurfaceKey", null)]
            val avatarVm = surface?.optJSONObject("avatar")?.optJSONObject("avatarViewModel")
            val authorHandle = props.optString("authorButtonA11y", null)
                ?.takeIf { it.isNotBlank() }
                ?: avatarVm?.optString("accessibilityText", null)?.takeIf { it.isNotBlank() }
                ?: continue
            val toolbar = entity.optJSONObject("toolbar")
            val likeCount = toolbar?.optString("likeCountNotliked", null)
                ?.takeIf { it.isNotBlank() }
                ?: toolbar?.optString("likeCountLiked", null)?.takeIf { it.isNotBlank() }
            val replyCount = toolbar?.optString("replyCount", null)
                ?.takeIf { it.isNotBlank() }
            val stateKey = props.optString("toolbarStateKey", null)
                ?.takeIf { it.isNotBlank() }
                ?: viewModel.optString("toolbarStateKey", null)?.takeIf { it.isNotBlank() }
            val heartState = stateKey?.let { toolbarStates[it]?.optString("heartState", "") } ?: ""
            val hearted = heartState.contains("HEARTED") && !heartState.contains("UNHEARTED")
            val sources = avatarVm?.optJSONObject("image")?.optJSONArray("sources")
            val avatarUrl = if (sources != null && sources.length() > 0) {
                sources.optJSONObject(sources.length() - 1)?.optString("url", null)
                    ?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val channelId = avatarVm?.optJSONObject("endpoint")
                ?.optJSONObject("innertubeCommand")
                ?.optJSONObject("browseEndpoint")
                ?.optString("browseId", null)?.takeIf { it.isNotBlank() }
            var replyToken: String? = null
            val replyContents = thread?.optJSONObject("replies")
                ?.optJSONObject("commentRepliesRenderer")
                ?.optJSONArray("contents")
            if (replyContents != null) {
                for (i in 0 until replyContents.length()) {
                    val tok = findTokenAnywhere(replyContents.optJSONObject(i))
                    if (tok != null) {
                        replyToken = tok
                        break
                    }
                }
            }
            comments.add(
                Comment(
                    commentId = props.optString("commentId", null)
                        ?.takeIf { it.isNotBlank() }
                        ?: viewModel.optString("commentId", null)
                        ?: commentKey,
                    authorHandle = authorHandle,
                    avatarUrl = avatarUrl,
                    channelId = channelId,
                    publishedTimeText = props.optString("publishedTime", ""),
                    text = text,
                    likeCountText = likeCount,
                    replyCountText = replyCount,
                    hearted = hearted,
                    pinnedText = viewModel.optString("pinnedText", null)
                        ?.takeIf { it.isNotBlank() },
                    replyContinuationToken = replyToken,
                ),
            )
        }
        return CommentsPage(comments, nextPageToken, commentsOff = false)
    }
}

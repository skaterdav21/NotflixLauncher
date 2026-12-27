package com.liskovsoft.youtubeapi.community

import android.util.Base64
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.youtubeapi.comments.CommentsApi
import com.liskovsoft.youtubeapi.comments.CommentsApiParams
import com.liskovsoft.youtubeapi.comments.gen.getActiveCommentItem
import com.liskovsoft.youtubeapi.comments.gen.getDislikeParams
import com.liskovsoft.youtubeapi.comments.gen.getUnDislikeParams
import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder

/** A channel as its page introduces it. Every text is as YouTube writes it, in the engine's language. */
data class ChannelAbout(
    /** "@handle". */
    val handle: String?,
    /** "2.69M subscribers", "6.1K videos". */
    val facts: List<String>,
    val description: String?,
    /** The first link and how many more: "LinkedIn and 3 more links". */
    val links: String?,
    /** The wide strip a phone and the web show. */
    val banner: String?,
    val avatar: String?,
    val verified: Boolean,
    /** The tabs its page has beside Home. */
    val tabs: List<ChannelTab>
)

/** A tab of a channel's page, and the key that opens it. */
data class ChannelTab(val kind: Kind, val params: String) {
    /** [start]: how the tab's key begins, whatever language the names are in. */
    enum class Kind(internal val start: String) {
        VIDEOS("EgZ2aWRlb3"), SHORTS("EgZzaG9ydH"), LIVE("EgdzdHJlYW1z"), PLAYLISTS("EglwbGF5bGlzdH"), POSTS("EgVwb3N0c")
    }
}

/** A post from a channel's Posts tab. */
data class ChannelPost(val id: String, val text: String, val picture: String?, val published: String?, val likes: String?)

/** Ours: writing comments and replies as the signed-in account, and a channel's introduction. All blocking. */
object YouTubeCommunity {
    private val mApi = RetrofitHelper.create(CommunityApi::class.java)
    private val mComments = RetrofitHelper.create(CommentsApi::class.java)

    /** Posts [text] under the video. Throws unless YouTube says it took it. */
    fun comment(videoId: String, text: String) =
        check(RetrofitHelper.getWithErrors(mApi.createComment(query("createCommentParams", commentParams(videoId), text))))

    /** Posts [text] as a reply to [commentId]. Throws unless YouTube says it took it. */
    fun reply(videoId: String, commentId: String, text: String) =
        check(RetrofitHelper.getWithErrors(mApi.createReply(query("createReplyParams", replyParams(videoId, commentId), text))))

    /** Dislikes a comment, or with [on] false takes that back. [key]: what opens the comment. Throws when it can't be. */
    fun dislike(key: String, on: Boolean) {
        val comment = RetrofitHelper.get(mComments.getComments(CommentsApiParams.getCommentsQuery(key)))?.getActiveCommentItem()
        val action = checkNotNull(if (on) comment?.getDislikeParams() else comment?.getUnDislikeParams()) { "No dislike action for this comment" }
        RetrofitHelper.get(mComments.commentAction(CommentsApiParams.getActionQuery(action)))
    }

    /** The top of a channel's page, from the public page (asked without the account). Null when it has none. */
    fun about(channelId: String): ChannelAbout? {
        val page = RetrofitHelper.get(mApi.getChannelPage(PostDataHelper.createQueryWeb("\"browseId\":${JSONObject.quote(channelId)}")), false)
        val header = page?.header?.pageHeaderRenderer?.content?.pageHeaderViewModel ?: return null
        val facts = header.metadata?.contentMetadataViewModel?.metadataRows.orEmpty()
            .flatMap { it?.metadataParts.orEmpty() }.mapNotNull { it?.text?.content?.trim()?.takeIf(String::isNotEmpty) }
        return ChannelAbout(
            handle = facts.firstOrNull { it.startsWith("@") },
            facts = facts.filterNot { it.startsWith("@") },
            description = page.metadata?.channelMetadataRenderer?.description?.trim()?.takeIf { it.isNotEmpty() },
            links = header.attribution?.attributionViewModel
                ?.let { listOfNotNull(it.text?.content?.trim(), it.suffix?.content?.trim()).filter(String::isNotEmpty).joinToString(" ") }
                ?.takeIf { it.isNotEmpty() },
            banner = header.banner?.imageBannerViewModel?.image?.sources?.largest(),
            avatar = header.image?.decoratedAvatarViewModel?.avatar?.avatarViewModel?.image?.sources?.largest(),
            verified = header.title?.dynamicTextViewModel?.text?.attachmentRuns?.toString()?.contains("CHECK_CIRCLE") == true,
            tabs = page.contents?.twoColumnBrowseResultsRenderer?.tabs.orEmpty().mapNotNull { tab ->
                val params = tab?.tabRenderer?.endpoint?.browseEndpoint?.params ?: return@mapNotNull null
                ChannelTab.Kind.values().firstOrNull { params.startsWith(it.start) }?.let { ChannelTab(it, params) }
            }
        )
    }

    /** The newest posts of a channel, by its Posts tab's key. */
    fun posts(channelId: String, params: String): List<ChannelPost> {
        val query = PostDataHelper.createQueryWeb("\"browseId\":${JSONObject.quote(channelId)},\"params\":${JSONObject.quote(params)}")
        val page = checkNotNull(RetrofitHelper.get(mApi.getChannelPage(query), false)) { "No answer for the channel's posts" }
        return page.contents?.twoColumnBrowseResultsRenderer?.tabs.orEmpty()
            .flatMap { it?.tabRenderer?.content?.sectionListRenderer?.contents.orEmpty() }
            .flatMap { it?.itemSectionRenderer?.contents.orEmpty() }
            .mapNotNull { it?.backstagePostThreadRenderer?.post?.backstagePostRenderer }
            .mapNotNull { post ->
                val attached = post.backstageAttachment
                val image = attached?.backstageImageRenderer ?: attached?.postMultiImageRenderer?.images?.firstOrNull()?.backstageImageRenderer
                val picture = image?.image?.thumbnails?.largest()
                val text = post.contentText?.text?.trim().orEmpty()
                if (post.postId == null || (text.isEmpty() && picture == null)) null
                else ChannelPost(post.postId, text, picture, post.publishedTimeText?.text, post.voteCount?.text)
            }
    }

    private fun List<ChannelPage.Header.Sources.Source?>.largest() = mapNotNull { it }.maxByOrNull { it.width ?: 0 }?.url

    private fun check(answer: CommentPosted?) {
        val status = answer?.actionResult?.status
        check(status == "STATUS_SUCCEEDED") { "YouTube didn't take the comment: $status" }
    }

    private fun query(paramsName: String, params: String, text: String) =
        PostDataHelper.createQueryTV("\"$paramsName\":\"$params\",\"commentText\":${JSONObject.quote(text)}")

    /** Field 2: the video, 5: {1: 0}, 10: 7. As YouTube's own pages build it. */
    internal fun commentParams(videoId: String): String = encode { text(2, videoId); nested(); number(10, 7) }

    /** As [commentParams], with the comment replied to in field 4. */
    internal fun replyParams(videoId: String, commentId: String): String =
        encode { text(2, videoId); text(4, commentId); nested(); number(10, 7) }

    private fun encode(write: ByteArrayOutputStream.() -> Unit): String =
        URLEncoder.encode(Base64.encodeToString(ByteArrayOutputStream().apply(write).toByteArray(), Base64.NO_WRAP), "UTF-8")

    private fun ByteArrayOutputStream.text(field: Int, value: String) {
        val bytes = value.toByteArray()
        varint(field shl 3 or 2); varint(bytes.size); write(bytes, 0, bytes.size)
    }

    private fun ByteArrayOutputStream.nested() { varint(5 shl 3 or 2); varint(2); varint(1 shl 3); varint(0) }

    private fun ByteArrayOutputStream.number(field: Int, value: Int) { varint(field shl 3); varint(value) }

    private fun ByteArrayOutputStream.varint(value: Int) {
        var left = value
        while (left > 0x7f) { write(left and 0x7f or 0x80); left = left ushr 7 }
        write(left)
    }
}

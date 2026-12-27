package com.liskovsoft.youtubeapi.community

import com.google.gson.JsonElement
import com.liskovsoft.googlecommon.common.converters.gson.WithGson
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST

/** Ours: writing comments, and the top of a channel's page. SmartTube has neither. */
@WithGson
internal interface CommunityApi {
    @Headers("Content-Type: application/json")
    @POST("https://www.youtube.com/youtubei/v1/comment/create_comment")
    fun createComment(@Body query: String): Call<CommentPosted?>

    @Headers("Content-Type: application/json")
    @POST("https://www.youtube.com/youtubei/v1/comment/create_comment_reply")
    fun createReply(@Body query: String): Call<CommentPosted?>

    @Headers(
        "Content-Type: application/json",
        "User-Agent: " + DefaultHeaders.USER_AGENT_WEB,
        "Referer: https://www.youtube.com/"
    )
    @POST("https://www.youtube.com/youtubei/v1/browse")
    fun getChannelPage(@Body query: String): Call<ChannelPage?>
}

internal data class CommentPosted(val actionResult: ActionResult?) {
    data class ActionResult(val status: String?)
}

/** What the channel's page on the web has over its videos. */
internal data class ChannelPage(val header: Header?, val metadata: Metadata?, val contents: Contents?) {
    data class Contents(val twoColumnBrowseResultsRenderer: Columns?) {
        data class Columns(val tabs: List<Tab?>?)
        data class Tab(val tabRenderer: Renderer?)
        data class Renderer(val endpoint: Endpoint?, val content: Content?)
        data class Endpoint(val browseEndpoint: Browse?)
        data class Browse(val params: String?)
        data class Content(val sectionListRenderer: Sections?)
        data class Sections(val contents: List<Section?>?)
        data class Section(val itemSectionRenderer: Items?)
        data class Items(val contents: List<Item?>?)
        data class Item(val backstagePostThreadRenderer: Thread?)
        data class Thread(val post: Post?)
        data class Post(val backstagePostRenderer: PostRenderer?)
        data class PostRenderer(
            val postId: String?,
            val contentText: Runs?,
            val publishedTimeText: Runs?,
            val voteCount: Runs?,
            val backstageAttachment: Attachment?
        )
        data class Attachment(val backstageImageRenderer: Picture?, val postMultiImageRenderer: Pictures?)
        data class Pictures(val images: List<Attachment?>?)
        data class Picture(val image: Thumbnails?)
        data class Thumbnails(val thumbnails: List<Header.Sources.Source?>?)
        data class Runs(val runs: List<Run?>?, val simpleText: String?) {
            val text: String? get() = simpleText ?: runs?.joinToString("") { it?.text.orEmpty() }
        }
        data class Run(val text: String?)
    }
    data class Metadata(val channelMetadataRenderer: About?) {
        data class About(val description: String?)
    }
    data class Header(val pageHeaderRenderer: PageHeader?) {
        data class PageHeader(val content: Content?)
        data class Content(val pageHeaderViewModel: Model?)
        data class Title(val dynamicTextViewModel: Dynamic?) {
            data class Dynamic(val text: Marked?)
            /** The tick after a verified channel's name is a picture hung on the text. */
            data class Marked(val attachmentRuns: JsonElement?)
        }
        data class Model(
            val title: Title?,
            val image: Image?,
            val metadata: Facts?,
            val attribution: Attribution?,
            val banner: Banner?
        )
        data class Image(val decoratedAvatarViewModel: Decorated?) {
            data class Decorated(val avatar: Avatar?)
            data class Avatar(val avatarViewModel: AvatarModel?)
            data class AvatarModel(val image: Sources?)
        }
        data class Facts(val contentMetadataViewModel: Model?) {
            data class Model(val metadataRows: List<Row?>?)
            data class Row(val metadataParts: List<Part?>?)
            data class Part(val text: Text?)
        }
        data class Attribution(val attributionViewModel: Model?) {
            data class Model(val text: Text?, val suffix: Text?)
        }
        data class Banner(val imageBannerViewModel: Model?) {
            data class Model(val image: Sources?)
        }
        data class Sources(val sources: List<Source?>?) {
            data class Source(val url: String?, val width: Int?)
        }
        data class Text(val content: String?)
    }
}

package wtf.raz.noctu.opds

data class OpdsNavLink(
    val title: String,
    val href: String,
    val count: Int? = null,
)

data class OpdsBookEntry(
    val id: String,
    val title: String,
    val author: String,
    val summary: String? = null,
    val language: String? = null,
    val publisher: String? = null,
    val published: String? = null,
    val coverUrl: String? = null,
    val epubDownloadUrl: String,
    val fileSizeLabel: String? = null,
    val series: String? = null,
    val seriesIndex: Float? = null,
)

data class OpdsFeed(
    val title: String,
    val protocolVersion: String,
    val navigationLinks: List<OpdsNavLink>,
    val entries: List<OpdsBookEntry>,
    val nextPageUrl: String? = null,
    val searchUrl: String? = null,
)

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Downloading(val percent: Int) : DownloadState
    data class Completed(val bookId: String) : DownloadState
    data class Failed(val message: String) : DownloadState
}

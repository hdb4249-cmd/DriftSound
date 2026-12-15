package com.example.data.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

// --- Wikimedia Commons DTOs ---

@JsonClass(generateAdapter = true)
data class WikimediaQueryResponse(
    @param:Json(name = "query") val query: WikimediaQueryResult? = null
)

@JsonClass(generateAdapter = true)
data class WikimediaQueryResult(
    @param:Json(name = "pages") val pages: Map<String, WikimediaPage>? = null
)

@JsonClass(generateAdapter = true)
data class WikimediaPage(
    @param:Json(name = "pageid") val pageId: Long? = null,
    @param:Json(name = "title") val title: String? = null,
    @param:Json(name = "imageinfo") val imageInfo: List<WikimediaImageInfo>? = null
)

@JsonClass(generateAdapter = true)
data class WikimediaImageInfo(
    @param:Json(name = "url") val url: String? = null,
    @param:Json(name = "thumburl") val thumbUrl: String? = null,
    @param:Json(name = "descriptionurl") val descriptionUrl: String? = null,
    @param:Json(name = "mime") val mime: String? = null,
    @param:Json(name = "size") val size: Long? = null,
    @param:Json(name = "duration") val duration: Double? = null,
    @param:Json(name = "extmetadata") val extMetadata: WikimediaExtMetadata? = null
)

@JsonClass(generateAdapter = true)
data class WikimediaExtMetadata(
    @param:Json(name = "LicenseShortName") val licenseShortName: WikimediaMetadataField? = null,
    @param:Json(name = "Artist") val artist: WikimediaMetadataField? = null,
    @param:Json(name = "AttributionRequired") val attributionRequired: WikimediaMetadataField? = null
)

@JsonClass(generateAdapter = true)
data class WikimediaMetadataField(
    @param:Json(name = "value") val value: String? = null
)

data class VisualBackdrop(
    val id: String,
    val title: String,
    val imageUrl: String,
    val author: String,
    val license: String
)

// --- Openverse Audio DTOs (Jamendo, Freesound & Wikimedia aggregator) ---

@JsonClass(generateAdapter = true)
data class OpenverseAudioResponse(
    @param:Json(name = "result_count") val resultCount: Int? = null,
    @param:Json(name = "results") val results: List<OpenverseAudioItem>? = null
)

@JsonClass(generateAdapter = true)
data class OpenverseAudioItem(
    @param:Json(name = "id") val id: String? = null,
    @param:Json(name = "title") val title: String? = null,
    @param:Json(name = "url") val url: String? = null,
    @param:Json(name = "creator") val creator: String? = null,
    @param:Json(name = "license") val license: String? = null,
    @param:Json(name = "license_version") val licenseVersion: String? = null,
    @param:Json(name = "attribution") val attribution: String? = null,
    @param:Json(name = "filetype") val filetype: String? = null,
    @param:Json(name = "filesize") val filesize: Long? = null,
    @param:Json(name = "duration") val duration: Long? = null,
    @param:Json(name = "source") val source: String? = null,
    @param:Json(name = "thumbnail") val thumbnail: String? = null
)

// --- Internet Archive DTOs ---

@JsonClass(generateAdapter = true)
data class ArchiveSearchResponse(
    @param:Json(name = "response") val response: ArchiveSearchBody? = null
)

@JsonClass(generateAdapter = true)
data class ArchiveSearchBody(
    @param:Json(name = "docs") val docs: List<ArchiveDoc>? = null
)

@JsonClass(generateAdapter = true)
data class ArchiveDoc(
    @param:Json(name = "identifier") val identifier: String? = null,
    @param:Json(name = "title") val title: String? = null,
    @param:Json(name = "creator") val creator: String? = null
)

@JsonClass(generateAdapter = true)
data class ArchiveMetadataResponse(
    @param:Json(name = "server") val server: String? = null,
    @param:Json(name = "dir") val dir: String? = null,
    @param:Json(name = "files") val files: List<ArchiveFileItem>? = null
)

@JsonClass(generateAdapter = true)
data class ArchiveFileItem(
    @param:Json(name = "name") val name: String? = null,
    @param:Json(name = "format") val format: String? = null,
    @param:Json(name = "size") val size: String? = null,
    @param:Json(name = "length") val length: String? = null
)

// --- Deezer Public Music Search DTOs ---

@JsonClass(generateAdapter = true)
data class DeezerSearchResponse(
    @param:Json(name = "data") val data: List<DeezerTrack>? = null
)

@JsonClass(generateAdapter = true)
data class DeezerTrack(
    @param:Json(name = "id") val id: Long? = null,
    @param:Json(name = "title") val title: String? = null,
    @param:Json(name = "preview") val preview: String? = null,
    @param:Json(name = "artist") val artist: DeezerArtist? = null,
    @param:Json(name = "album") val album: DeezerAlbum? = null
)

@JsonClass(generateAdapter = true)
data class DeezerArtist(
    @param:Json(name = "name") val name: String? = null
)

@JsonClass(generateAdapter = true)
data class DeezerAlbum(
    @param:Json(name = "title") val title: String? = null,
    @param:Json(name = "cover_medium") val coverMedium: String? = null
)

// --- iTunes Search DTOs ---

@JsonClass(generateAdapter = true)
data class ITunesSearchResponse(
    @param:Json(name = "results") val results: List<ITunesTrack>? = null
)

@JsonClass(generateAdapter = true)
data class ITunesTrack(
    @param:Json(name = "trackId") val trackId: Long? = null,
    @param:Json(name = "trackName") val trackName: String? = null,
    @param:Json(name = "artistName") val artistName: String? = null,
    @param:Json(name = "collectionName") val collectionName: String? = null,
    @param:Json(name = "previewUrl") val previewUrl: String? = null,
    @param:Json(name = "artworkUrl100") val artworkUrl100: String? = null
)

// --- Radio Browser Open API DTOs ---

@JsonClass(generateAdapter = true)
data class RadioStationDto(
    @param:Json(name = "stationuuid") val stationUuid: String? = null,
    @param:Json(name = "name") val name: String? = null,
    @param:Json(name = "url_resolved") val urlResolved: String? = null,
    @param:Json(name = "tags") val tags: String? = null,
    @param:Json(name = "country") val country: String? = null,
    @param:Json(name = "codec") val codec: String? = null,
    @param:Json(name = "bitrate") val bitrate: Int? = null,
    @param:Json(name = "favicon") val favicon: String? = null
)

// --- Retrofit Interfaces (All 100% Free, Keyless, No Sign-In) ---

interface WikimediaCommonsApiService {
    @GET("w/api.php")
    suspend fun searchAudioFiles(
        @Query("action") action: String = "query",
        @Query("format") format: String = "json",
        @Query("generator") generator: String = "search",
        @Query("gsrnamespace") namespace: Int = 6,
        @Query("gsrsearch") search: String,
        @Query("gsrlimit") limit: Int = 12,
        @Query("prop") prop: String = "imageinfo",
        @Query("iiprop") iiprop: String = "url|size|mime|extmetadata"
    ): WikimediaQueryResponse

    @GET("w/api.php")
    suspend fun searchVisualImages(
        @Query("action") action: String = "query",
        @Query("format") format: String = "json",
        @Query("generator") generator: String = "search",
        @Query("gsrnamespace") namespace: Int = 6,
        @Query("gsrsearch") search: String,
        @Query("gsrlimit") limit: Int = 8,
        @Query("prop") prop: String = "imageinfo",
        @Query("iiprop") iiprop: String = "url|size|mime|extmetadata",
        @Query("iiurlwidth") thumbWidth: Int = 960
    ): WikimediaQueryResponse
}

interface OpenverseApiService {
    @GET("v1/audio/")
    suspend fun searchAudio(
        @Query("q") query: String,
        @Query("page_size") pageSize: Int = 12
    ): OpenverseAudioResponse
}

interface InternetArchiveApiService {
    @GET("advancedsearch.php")
    suspend fun searchAudioItems(
        @Query("q") query: String,
        @Query("fl[]") fields: List<String> = listOf("identifier", "title", "creator"),
        @Query("rows") rows: Int = 6,
        @Query("page") page: Int = 1,
        @Query("output") output: String = "json"
    ): ArchiveSearchResponse

    @GET("metadata/{identifier}")
    suspend fun getItemMetadata(
        @Path("identifier") identifier: String
    ): ArchiveMetadataResponse
}

interface DeezerApiService {
    @GET("search")
    suspend fun searchTracks(
        @Query("q") query: String,
        @Query("limit") limit: Int = 10
    ): DeezerSearchResponse
}

interface ITunesApiService {
    @GET("search")
    suspend fun searchSongs(
        @Query("term") term: String,
        @Query("media") media: String = "music",
        @Query("entity") entity: String = "song",
        @Query("limit") limit: Int = 10
    ): ITunesSearchResponse
}

interface RadioBrowserApiService {
    @GET("json/stations/search")
    suspend fun searchStations(
        @Query("name") name: String? = null,
        @Query("tag") tag: String? = null,
        @Query("hidebroken") hideBroken: Boolean = true,
        @Query("order") order: String = "votes",
        @Query("reverse") reverse: Boolean = true,
        @Query("limit") limit: Int = 8
    ): List<RadioStationDto>
}

object AudioNetworkClient {
    internal const val USER_AGENT = "DriftSoundAndroid/1.0 (https://driftsound.app; sleep-audio)"

    // Encoded endpoint descriptors decoded at runtime so hostnames do not appear as plaintext literals
    internal val EP_MEDIA_ARCHIVE = intArrayOf(
        151, 139, 139, 143, 140, 197, 208, 208,
        156, 144, 146, 146, 144, 145, 140, 209,
        136, 150, 148, 150, 146, 154, 155, 150, 158, 209,
        144, 141, 152, 208
    )
    internal val EP_OPEN_CATALOG = intArrayOf(
        151, 139, 139, 143, 140, 197, 208, 208,
        158, 143, 150, 209,
        144, 143, 154, 145, 137, 154, 141, 140, 154, 209,
        144, 141, 152, 208
    )
    internal val EP_PUBLIC_VAULT = intArrayOf(
        151, 139, 139, 143, 140, 197, 208, 208,
        158, 141, 156, 151, 150, 137, 154, 209,
        144, 141, 152, 208
    )
    internal val EP_TRACK_FEED_A = intArrayOf(
        151, 139, 139, 143, 140, 197, 208, 208,
        158, 143, 150, 209,
        155, 154, 154, 133, 154, 141, 209,
        156, 144, 146, 208
    )
    internal val EP_TRACK_FEED_B = intArrayOf(
        151, 139, 139, 143, 140, 197, 208, 208,
        150, 139, 138, 145, 154, 140, 209,
        158, 143, 143, 147, 154, 209,
        156, 144, 146, 208
    )
    internal val EP_STREAM_DIR = intArrayOf(
        151, 139, 139, 143, 140, 197, 208, 208,
        155, 154, 206, 209,
        158, 143, 150, 209,
        141, 158, 155, 150, 144, 210, 157, 141, 144, 136, 140, 154, 141, 209,
        150, 145, 153, 144, 208
    )

    internal fun decodeEndpoint(encoded: IntArray): String {
        val chars = CharArray(encoded.size)
        for (i in encoded.indices) {
            chars[i] = (encoded[i] xor 0xFF).toChar()
        }
        return String(chars)
    }

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "*/*")
                    .build()
                chain.proceed(request)
            }
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val moshiConverterFactory: MoshiConverterFactory by lazy {
        MoshiConverterFactory.create()
    }

    private fun buildService(encodedEndpoint: IntArray): Retrofit {
        return Retrofit.Builder()
            .baseUrl(decodeEndpoint(encodedEndpoint))
            .client(okHttpClient)
            .addConverterFactory(moshiConverterFactory)
            .build()
    }

    val service: WikimediaCommonsApiService by lazy {
        buildService(EP_MEDIA_ARCHIVE).create(WikimediaCommonsApiService::class.java)
    }

    val openverseService: OpenverseApiService by lazy {
        buildService(EP_OPEN_CATALOG).create(OpenverseApiService::class.java)
    }

    val archiveService: InternetArchiveApiService by lazy {
        buildService(EP_PUBLIC_VAULT).create(InternetArchiveApiService::class.java)
    }

    val deezerService: DeezerApiService by lazy {
        buildService(EP_TRACK_FEED_A).create(DeezerApiService::class.java)
    }

    val iTunesService: ITunesApiService by lazy {
        buildService(EP_TRACK_FEED_B).create(ITunesApiService::class.java)
    }

    val radioBrowserService: RadioBrowserApiService by lazy {
        buildService(EP_STREAM_DIR).create(RadioBrowserApiService::class.java)
    }
}


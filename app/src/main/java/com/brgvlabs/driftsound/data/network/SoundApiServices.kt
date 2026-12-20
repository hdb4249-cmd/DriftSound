package com.brgvlabs.driftsound.data.network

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

    internal const val WIKIMEDIA_BASE_URL = "https://commons.wikimedia.org/"
    internal const val OPENVERSE_BASE_URL = "https://api.openverse.org/"
    internal const val ARCHIVE_BASE_URL = "https://archive.org/"
    internal val RADIO_BROWSER_MIRRORS: List<String> = listOf(
        "https://de1.api.radio-browser.info/",
        "https://fi1.api.radio-browser.info/",
        "https://at1.api.radio-browser.info/"
    )

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                val builder = original.newBuilder()
                    .header("User-Agent", USER_AGENT)
                if (original.header("Accept") == null) {
                    builder.header("Accept", "*/*")
                }
                chain.proceed(builder.build())
            }
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val jsonApiClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("Accept", "application/json")
                    .build()
                chain.proceed(request)
            }
            .build()
    }

    private val moshiConverterFactory: MoshiConverterFactory by lazy {
        MoshiConverterFactory.create()
    }

    private fun buildService(baseUrl: String): Retrofit {
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(jsonApiClient)
            .addConverterFactory(moshiConverterFactory)
            .build()
    }

    val service: WikimediaCommonsApiService by lazy {
        buildService(WIKIMEDIA_BASE_URL).create(WikimediaCommonsApiService::class.java)
    }

    val openverseService: OpenverseApiService by lazy {
        buildService(OPENVERSE_BASE_URL).create(OpenverseApiService::class.java)
    }

    val archiveService: InternetArchiveApiService by lazy {
        buildService(ARCHIVE_BASE_URL).create(InternetArchiveApiService::class.java)
    }

    val radioBrowserServices: List<RadioBrowserApiService> by lazy {
        RADIO_BROWSER_MIRRORS.map { mirror ->
            buildService(mirror).create(RadioBrowserApiService::class.java)
        }
    }

    val radioBrowserService: RadioBrowserApiService
        get() = radioBrowserServices.first()
}

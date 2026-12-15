package wtf.raz.noctu

import android.content.Context
import okhttp3.OkHttpClient
import wtf.raz.noctu.core.async.HttpClientFactory
import wtf.raz.noctu.core.async.KeyedMutex
import wtf.raz.noctu.core.db.NoctuDatabase
import wtf.raz.noctu.core.prefs.AppPreferencesRepository
import wtf.raz.noctu.core.prefs.LayoutPreferencesRepository
import wtf.raz.noctu.core.prefs.appPreferencesDataStore
import wtf.raz.noctu.core.prefs.layoutPreferencesDataStore
import wtf.raz.noctu.core.security.AndroidKeystoreSecretStore
import wtf.raz.noctu.core.security.SecretStore
import wtf.raz.noctu.kosync.KoSyncClient
import wtf.raz.noctu.kosync.KoSyncCoordinator
import wtf.raz.noctu.library.BookStorage
import wtf.raz.noctu.library.LibraryRepository
import wtf.raz.noctu.opds.OpdsClient
import wtf.raz.noctu.opds.OpdsDownloadManager
import wtf.raz.noctu.renderer.ChapterPageCache

/** Manual constructor-injection container wiring Noctu's domain modules. */
class AppContainer(
    val appContext: Context,
) {
    val applicationId: String = BuildConfig.APPLICATION_ID

    val database: NoctuDatabase by lazy {
        NoctuDatabase.create(appContext)
    }

    val layoutPreferences: LayoutPreferencesRepository by lazy {
        LayoutPreferencesRepository(appContext.layoutPreferencesDataStore)
    }

    val appPreferences: AppPreferencesRepository by lazy {
        AppPreferencesRepository(appContext.appPreferencesDataStore)
    }

    val secretStore: SecretStore by lazy {
        AndroidKeystoreSecretStore(appContext)
    }

    val httpClient: OkHttpClient by lazy {
        HttpClientFactory.create()
    }

    val bookSyncMutex: KeyedMutex<String> = KeyedMutex()

    val bookStorage: BookStorage by lazy {
        BookStorage(appContext)
    }

    val libraryRepository: LibraryRepository by lazy {
        LibraryRepository(appContext, database, bookStorage)
    }

    val chapterPageCache: ChapterPageCache by lazy {
        ChapterPageCache(maxEntries = 3)
    }

    val opdsClient: OpdsClient by lazy {
        OpdsClient(httpClient)
    }

    val opdsDownloadManager: OpdsDownloadManager by lazy {
        OpdsDownloadManager(
            httpClient = httpClient,
            bookStorage = bookStorage,
            libraryRepository = libraryRepository,
            onBookRefreshed = { bookId -> chapterPageCache.clearForBook(bookId) },
        )
    }

    val koSyncClient: KoSyncClient by lazy {
        KoSyncClient(httpClient)
    }

    val koSyncCoordinator: KoSyncCoordinator by lazy {
        KoSyncCoordinator(
            context = appContext,
            database = database,
            appPreferences = appPreferences,
            secretStore = secretStore,
            client = koSyncClient,
            bookMutex = bookSyncMutex,
            bookStorage = bookStorage,
        )
    }
}

package pl.karteczki

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class App : Application(), Configuration.Provider {
    override val workManagerConfiguration get() = Configuration.Builder().build()

    val repo by lazy { Repo(this, ::syncSoon) {
        Reminders.update(this, it)
        refreshWidgets()
    } }
    private val online = Constraints(requiredNetworkType = NetworkType.CONNECTED)

    override fun onCreate() {
        super.onCreate()
        val work = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES).setConstraints(online).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("periodic", ExistingPeriodicWorkPolicy.KEEP, work)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var widgetJob: Job? = null

    /** Edytor zapisuje co pół sekundy, widżety wystarczy odświeżyć po ostatniej zmianie. */
    private fun refreshWidgets() {
        widgetJob?.cancel()
        widgetJob = scope.launch {
            delay(700)
            updateWidgets(this@App)
        }
    }

    /** Kilka sekund po ostatniej zmianie; offline czeka na sieć, także po zamknięciu aplikacji. */
    private fun syncSoon() {
        val work = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).setInitialDelay(5, TimeUnit.SECONDS).build()
        WorkManager.getInstance(this).enqueueUniqueWork("edit", ExistingWorkPolicy.REPLACE, work)
    }
}

val Context.repo get() = (applicationContext as App).repo

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork() = when {
        applicationContext.repo.sync() -> Result.success()
        runAttemptCount < 5 -> Result.retry()
        else -> Result.failure()
    }
}

package dev.androidagent.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.*

/** One catch-up after leaving Mike, plus a persistent network check for later changes. */
internal class DesktopSyncJobs(context: Context) {
    private val scheduler = context.getSystemService(JobScheduler::class.java)
    private val service = ComponentName(context, DesktopSyncJobService::class.java)

    fun reconcile(enabled: Boolean, leaving: Boolean) {
        if (!enabled) {
            scheduler.cancel(CATCH_UP)
            scheduler.cancel(PERIODIC)
            return
        }
        // Replacing a job with the same ID would stop it and reset its timer.
        if (scheduler.getPendingJob(PERIODIC) == null) {
            scheduler.schedule(networkJob(PERIODIC).setPeriodic(15 * 60_000L).setPersisted(true).build())
        }
        if (leaving && scheduler.getPendingJob(CATCH_UP) == null) {
            scheduler.schedule(networkJob(CATCH_UP).setMinimumLatency(1_000L).build())
        }
    }

    private fun networkJob(id: Int) =
        JobInfo.Builder(id, service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

    companion object {
        const val CATCH_UP = 47652
        const val PERIODIC = 47653
    }
}

class DesktopSyncJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val sync = (application as AgentApplication).graph.desktopChatSync
        val id = params.jobId
        val task = scope.launch(start = CoroutineStart.LAZY) {
            val retry = try {
                sync.background()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A locked or temporarily unavailable pairing can wait for the periodic job.
                false
            }
            if (running.remove(id, coroutineContext.job)) jobFinished(params, retry)
        }
        running.put(id, task)?.cancel()
        task.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return params.jobId == DesktopSyncJobs.CATCH_UP
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

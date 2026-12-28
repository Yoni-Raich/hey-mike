package dev.androidagent.app

import android.app.Application
import android.app.job.JobScheduler
import android.content.ComponentName
import android.net.NetworkCapabilities
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = Application::class, manifest = Config.NONE)
class DesktopSyncJobsTest {
    @Test fun persistentCheckAndOneCatchUpShareNoPrivateDataAndStopTogether() {
        val app = RuntimeEnvironment.getApplication()
        val jobs = DesktopSyncJobs(app)
        val scheduler = app.getSystemService(JobScheduler::class.java)
        jobs.reconcile(enabled = true, leaving = false)
        assertNull(scheduler.getPendingJob(DesktopSyncJobs.CATCH_UP))
        val check = checkNotNull(scheduler.getPendingJob(DesktopSyncJobs.PERIODIC))
        assertTrue(check.isPeriodic && check.isPersisted)
        assertEquals(900_000L, check.intervalMillis)
        repeat(2) { jobs.reconcile(enabled = true, leaving = true) }
        val once = checkNotNull(scheduler.getPendingJob(DesktopSyncJobs.CATCH_UP))
        assertFalse(once.isPeriodic)
        assertEquals(2, scheduler.allPendingJobs.size)
        for (job in listOf(once, check)) {
            assertEquals(ComponentName(app, DesktopSyncJobService::class.java), job.service)
            assertNotNull(job.requiredNetwork)
            assertFalse(job.requiredNetwork!!.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            assertTrue(job.extras.isEmpty)
        }
        jobs.reconcile(enabled = false, leaving = true)
        assertTrue(scheduler.allPendingJobs.isEmpty())
    }
}

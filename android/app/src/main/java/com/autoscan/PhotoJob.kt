package com.autoscan

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.MediaStore
import android.util.Log

/** Runs when the system sees a change in the images table; uploads whatever is new. */
class PhotoJob : JobService() {
    @Volatile
    private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        stopped = false
        Thread {
            val ok = try {
                Uploader.syncNew(this) { stopped }
            } catch (e: Exception) {
                Log.w("autoscan", "sync failed", e)
                false
            }
            jobFinished(params, !ok) // !ok -> system retries with backoff
            // A content-trigger job fires once; arm it again. Doing it after jobFinished avoids cancelling ourselves.
            if (ok) schedule(this)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return true
    }

    companion object {
        private const val JOB_ID = 1

        fun schedule(ctx: Context) {
            val info = JobInfo.Builder(JOB_ID, ComponentName(ctx, PhotoJob::class.java))
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
                    )
                )
                .setTriggerContentUpdateDelay(1_000) // let the camera app finish writing
                .setTriggerContentMaxDelay(5_000)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED) // Wi-Fi only; a LAN server is unreachable on mobile data
                .build() // setPersisted is rejected for content-trigger jobs; BootReceiver re-arms after reboot
            ctx.getSystemService(JobScheduler::class.java).schedule(info)
        }
    }
}

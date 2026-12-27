package mk.ry.redollars.push

import android.app.job.JobParameters
import android.app.job.JobService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import mk.ry.redollars.data.MessageRepository
import javax.inject.Inject

@AndroidEntryPoint
class MentionJob : JobService() {
    @Inject lateinit var repo: MessageRepository
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch {
            try {
                repo.checkBackgroundMentions()
            } finally {
                if (isActive) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false
    }
}

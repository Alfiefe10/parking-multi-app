package com.alfiefe.parking.detect

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.alfiefe.parking.app

/** Reserva de [CaptureService]: en segundo plano el sistema da menos posiciones. */
class CaptureWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        inputData.getString(PARKING_ID)?.let { applicationContext.app.finishParking(it) }
        return Result.success()
    }

    companion object {
        private const val PARKING_ID = "parking"

        fun enqueue(context: Context, parkingId: String) {
            val request = OneTimeWorkRequestBuilder<CaptureWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(workDataOf(PARKING_ID to parkingId))
                .build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}

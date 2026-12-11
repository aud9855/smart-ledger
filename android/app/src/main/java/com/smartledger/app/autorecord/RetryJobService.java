package com.smartledger.app.autorecord;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** 네트워크가 다시 연결되면 대기 중인 거래를 전송한다 */
public class RetryJobService extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> jobFinished(params, !TransactionSender.flush(this))).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // 도중에 끊기면 다시 예약
    }
}

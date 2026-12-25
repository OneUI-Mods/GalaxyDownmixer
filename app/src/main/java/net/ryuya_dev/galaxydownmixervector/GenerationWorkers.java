package net.ryuya_dev.galaxydownmixervector;

import dev.ryuya.xposedkit.AutoDeoptSession;
import java.util.ArrayList;

/** 世代ごとの起動処理・保護状態通知・安定判定と、最適化解除の終了をまとめて管理する。 */
final class GenerationWorkers {
    private final ArrayList<Thread> threads = new ArrayList<>();
    private AutoDeoptSession deopt;
    private boolean retired;

    synchronized boolean start(String name, Runnable task) {
        if (retired) return false;
        threads.removeIf(thread -> !thread.isAlive());
        Thread worker = new Thread(task, name);
        threads.add(worker);
        worker.start();
        return true;
    }

    synchronized void track(AutoDeoptSession session) {
        if (retired || deopt != null) throw new IllegalStateException("Inactive generation");
        deopt = session;
    }

    /** 退避できない間は現世代のフックと安定判定タイマーを維持する。 */
    synchronized boolean tryRetire(Runnable save) {
        if (retired || threads.stream().anyMatch(Thread::isAlive)) return false;
        if (deopt != null) {
            boolean busy = deopt.isWorkerRunning();
            deopt.requestRetire();
            if (!deopt.awaitRetire(0L) || busy) return false;
        }
        save.run();
        retired = true;
        deopt = null;
        threads.clear();
        return true;
    }
}

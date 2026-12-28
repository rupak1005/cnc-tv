package app.cnctv.data.repo

import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared bounded daemon thread pool for leaf network I/O across catalog, playlist,
 * and live-event repositories, avoiding repeated thread-pool creation/teardown storms.
 */
object SharedNetworkPool {

    private val threadSeq = AtomicInteger(1)

    val ioExecutor: ExecutorService = ThreadPoolExecutor(
        /* corePoolSize = */ 6,
        /* maximumPoolSize = */ 8,
        /* keepAliveTime = */ 30L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue<Runnable>(),
        ThreadFactory { runnable ->
            Thread(runnable, "cnctv-io-${threadSeq.getAndIncrement()}").apply {
                isDaemon = true
            }
        }
    ).apply {
        allowCoreThreadTimeOut(true)
    }
}

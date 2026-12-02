package miku.moe.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
object MangaCoroutines {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @JvmStatic fun io(block: Runnable) = MangaRequestScope.current().let { request ->
        scope.launch(Dispatchers.IO) { MangaRequestScope.runWith(request, block) }.also { job ->
            request?.onCancel { job.cancel() }
        }
    }
    @JvmStatic fun main(block: Runnable) = MangaRequestScope.current().let { request ->
        scope.launch(Dispatchers.Main.immediate) { MangaRequestScope.runWith(request, block) }.also { job ->
            request?.onCancel { job.cancel() }
        }
    }
}

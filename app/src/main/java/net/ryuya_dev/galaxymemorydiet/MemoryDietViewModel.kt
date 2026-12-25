package net.ryuya_dev.galaxymemorydiet

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.BundledModuleAction
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.DeviceSnapshot
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.Loaded
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.SnapshotError
import java.util.concurrent.Executors

/** 画面の再生成をまたいで端末操作と直前の正常な表示内容を保持する。 */
class MemoryDietViewModel(application: Application) : AndroidViewModel(application) {
    enum class Operation { REFRESH, INSTALL, UPDATE, APPLY, DROP_SLAB, RESTORE }

    sealed interface Notice {
        data class Installed(val update: Boolean, val result: MemoryDietRepository.InstallationResult) : Notice
        data class Applied(val result: MemoryDietRepository.ApplyResult) : Notice
        data class Dropped(val result: MemoryDietRepository.SlabDropResult) : Notice
        data class Restored(val result: RootShell.Result) : Notice
    }

    data class State(
        val snapshot: DeviceSnapshot = DeviceSnapshot.noRoot(),
        val error: SnapshotError? = null,
        val operation: Operation? = null,
        val notice: Notice? = null,
    ) {
        val canApply: Boolean get() = operation == null && error == null && snapshot.canApply

        val needsAttention: Boolean
            get() = when (notice) {
                is Notice.Installed -> notice.result.apply?.let { !it.success || it.deferredOrUnsupported } ?: true
                is Notice.Applied -> !notice.result.success || notice.result.deferredOrUnsupported
                is Notice.Dropped -> !notice.result.success
                is Notice.Restored -> !notice.result.isSuccess
                null -> false
            }

        fun refreshed(result: MemoryDietRepository.SnapshotResult, notice: Notice?): State =
            when (result) {
                is Loaded -> State(result.snapshot, notice = notice)
                is SnapshotError -> State(snapshot, error = result, notice = notice)
            }
    }

    private val repository = MemoryDietRepository()
    private val executor = Executors.newSingleThreadExecutor()
    private val screen = MutableLiveData(State())
    val state: LiveData<State> = screen
    private var autoUpdateAttempted = false

    init {
        refresh()
    }

    fun refresh() {
        submit(Operation.REFRESH) { null }
    }

    fun install(update: Boolean) {
        val current = screen.value ?: return
        val action = if (update) BundledModuleAction.UPDATE else BundledModuleAction.INSTALL
        if (current.error != null || moduleAction(current.snapshot) != action) return
        submit(if (update) Operation.UPDATE else Operation.INSTALL) {
            Notice.Installed(update, repository.installBundledModule(getApplication()))
        }
    }

    fun save(config: MemoryDietConfig, reason: String) {
        submit(Operation.APPLY) { Notice.Applied(repository.saveAndApply(config, reason)) }
    }

    fun reapply() {
        submit(Operation.APPLY) { Notice.Applied(repository.reapplyNow()) }
    }

    fun dropSlab() {
        submit(Operation.DROP_SLAB) { Notice.Dropped(repository.dropSlab()) }
    }

    fun restore() {
        submit(Operation.RESTORE) { Notice.Restored(repository.restoreDefaults()) }
    }

    private fun submit(operation: Operation, work: () -> Notice?) {
        val current = screen.value ?: return
        if (current.operation != null) return
        when (operation) {
            Operation.REFRESH, Operation.INSTALL, Operation.UPDATE -> Unit
            else -> if (!current.canApply) return
        }
        screen.value = current.copy(operation = operation, notice = null)
        executor.execute {
            val notice = work()
            if (executor.isShutdown) return@execute
            // 導入や適用に失敗した場合も、変更済みの部分を含めて実状態を再取得する。
            val refreshed = current.refreshed(repository.loadSnapshot(), notice)
            if (executor.isShutdown) return@execute
            if (operation == Operation.REFRESH && refreshed.error == null && !autoUpdateAttempted &&
                moduleAction(refreshed.snapshot) == BundledModuleAction.UPDATE
            ) {
                autoUpdateAttempted = true
                screen.postValue(refreshed.copy(operation = Operation.UPDATE))
                val result = repository.installBundledModule(getApplication())
                screen.postValue(refreshed.refreshed(repository.loadSnapshot(), Notice.Installed(true, result)))
            } else {
                screen.postValue(refreshed)
            }
        }
    }

    private var displayed: Notice? = null

    fun shouldNotify(notice: Notice): Boolean {
        if (displayed === notice) return false
        displayed = notice
        return true
    }

    override fun onCleared() {
        // 実行中の再構築は途中で止めず、新たな処理だけを受け付けない。
        executor.shutdown()
    }

    companion object {
        fun moduleAction(snapshot: DeviceSnapshot): BundledModuleAction =
            MemoryDietRepository.determineBundledModuleAction(snapshot, BuildConfig.BUNDLED_MODULE_VERSION_CODE)
    }
}

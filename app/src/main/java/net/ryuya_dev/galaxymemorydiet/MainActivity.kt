package net.ryuya_dev.galaxymemorydiet

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.DynamicColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textview.MaterialTextView
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.BundledModuleAction
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.SnapshotError
import net.ryuya_dev.galaxymemorydiet.MemoryDietRepository.ZramResult
import net.ryuya_dev.galaxymemorydiet.MemoryDietViewModel.Notice
import net.ryuya_dev.galaxymemorydiet.MemoryDietViewModel.Operation
import java.util.Locale

/**
 * Galaxy Memory Diet のメイン管理画面。
 * メモリ・ZRAM・VM のライブ状態を表示し、設定変更を即時反映・永続化する。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var model: MemoryDietViewModel

    private lateinit var rootView: View
    private lateinit var contentContainer: View
    private lateinit var actionDock: View

    private lateinit var appVersionView: MaterialTextView
    private lateinit var statusCard: MaterialCardView
    private lateinit var statusIcon: ImageView
    private lateinit var statusLabel: MaterialTextView
    private lateinit var refreshButton: MaterialButton
    private lateinit var statusTitle: MaterialTextView
    private lateinit var statusMessage: MaterialTextView
    private lateinit var statusProgress: LinearProgressIndicator
    private lateinit var moduleActionButton: MaterialButton

    private lateinit var metricModule: MaterialTextView
    private lateinit var metricMemAvail: MaterialTextView
    private lateinit var metricZram: MaterialTextView
    private lateinit var metricSlab: MaterialTextView
    private lateinit var metricVm: MaterialTextView
    private lateinit var metricCachedTrace: MaterialTextView

    private lateinit var zramChipGroup: ChipGroup
    private lateinit var chipZramLz4: Chip
    private lateinit var chipZramZstd: Chip
    private lateinit var chipZramLzo: Chip
    private lateinit var chipZramLzoRle: Chip
    private lateinit var chipZramKeep: Chip

    private lateinit var swappinessChipGroup: ChipGroup
    private lateinit var vfsChipGroup: ChipGroup
    private lateinit var cachedChipGroup: ChipGroup
    private lateinit var emptyTimeChipGroup: ChipGroup

    private lateinit var toggleContainer: LinearLayout
    private lateinit var switchThpMadvise: MaterialSwitch
    private lateinit var switchPageClusterZero: MaterialSwitch
    private lateinit var switchDisableBgTracing: MaterialSwitch
    private lateinit var switchRamOnlyZram: MaterialSwitch

    private lateinit var logText: MaterialTextView
    private lateinit var restoreButton: MaterialButton
    private lateinit var reapplyButton: MaterialButton
    private lateinit var dropSlabButton: MaterialButton

    private var currentConfig: MemoryDietConfig = MemoryDietConfig.defaults()
    private var bindingUi: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        if (isMaterialYouEnabled(this)) DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        bindViews()
        val appearance = addMaterialYouCard(findViewById(R.id.contentContainer))
        appearance.findViewById<MaterialButton>(R.id.openLicenses).setOnClickListener {
            startActivity(Intent(this, LicensesActivity::class.java))
        }
        setupEdgeToEdgeInsets()
        appVersionView.text = "v${BuildConfig.VERSION_NAME}"
        buildToggleRows()
        model = ViewModelProvider(this)[MemoryDietViewModel::class.java]
        bindInteractions()
        model.state.observe(this, ::renderState)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        // Android によるチップ復元をユーザー操作として保存しない。
        bindingUi = true
        try {
            super.onRestoreInstanceState(savedInstanceState)
        } finally {
            bindingUi = false
        }
        model.state.value?.let { renderControls(it.snapshot) }
    }

    private fun bindViews() {
        rootView = findViewById(R.id.root)
        contentContainer = findViewById(R.id.contentContainer)
        actionDock = findViewById(R.id.actionDock)

        appVersionView = findViewById(R.id.appVersion)
        statusCard = findViewById(R.id.statusCard)
        statusIcon = findViewById(R.id.statusIcon)
        statusLabel = findViewById(R.id.statusLabel)
        refreshButton = findViewById(R.id.refreshButton)
        statusTitle = findViewById(R.id.statusTitle)
        statusMessage = findViewById(R.id.statusMessage)
        statusProgress = findViewById(R.id.statusProgress)
        moduleActionButton = findViewById(R.id.moduleActionButton)

        metricModule = findViewById(R.id.metricModule)
        metricMemAvail = findViewById(R.id.metricMemAvail)
        metricZram = findViewById(R.id.metricZram)
        metricSlab = findViewById(R.id.metricSlab)
        metricVm = findViewById(R.id.metricVm)
        metricCachedTrace = findViewById(R.id.metricCachedTrace)

        zramChipGroup = findViewById(R.id.zramChipGroup)
        chipZramLz4 = findViewById(R.id.chipZramLz4)
        chipZramZstd = findViewById(R.id.chipZramZstd)
        chipZramLzo = findViewById(R.id.chipZramLzo)
        chipZramLzoRle = findViewById(R.id.chipZramLzoRle)
        chipZramKeep = findViewById(R.id.chipZramKeep)

        swappinessChipGroup = findViewById(R.id.swappinessChipGroup)
        vfsChipGroup = findViewById(R.id.vfsChipGroup)
        cachedChipGroup = findViewById(R.id.cachedChipGroup)
        emptyTimeChipGroup = findViewById(R.id.emptyTimeChipGroup)

        toggleContainer = findViewById(R.id.toggleContainer)
        logText = findViewById(R.id.logText)
        restoreButton = findViewById(R.id.restoreButton)
        reapplyButton = findViewById(R.id.reapplyButton)
        dropSlabButton = findViewById(R.id.dropSlabButton)
    }

    private fun setupEdgeToEdgeInsets() {
        val baseTop = contentContainer.paddingTop
        val baseBottom = actionDock.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            contentContainer.setPadding(
                contentContainer.paddingLeft,
                baseTop + bars.top,
                contentContainer.paddingRight,
                contentContainer.paddingBottom,
            )
            actionDock.setPadding(
                actionDock.paddingLeft,
                actionDock.paddingTop,
                actionDock.paddingRight,
                baseBottom + bars.bottom,
            )
            insets
        }
    }

    private fun buildToggleRows() {
        toggleContainer.removeAllViews()
        switchThpMadvise = addToggleRow(R.string.feat_thp_title, R.string.feat_thp_desc)
        switchPageClusterZero =
            addToggleRow(R.string.feat_page_cluster_title, R.string.feat_page_cluster_desc)
        switchDisableBgTracing =
            addToggleRow(R.string.feat_no_trace_title, R.string.feat_no_trace_desc)
        switchRamOnlyZram =
            addToggleRow(R.string.feat_ram_only_zram_title, R.string.feat_ram_only_zram_desc)
    }

    private fun addToggleRow(titleRes: Int, descRes: Int): MaterialSwitch {
        val row = LayoutInflater.from(this).inflate(R.layout.item_toggle_row, toggleContainer, false)
        val titleView: MaterialTextView = row.findViewById(R.id.rowTitle)
        val descView: MaterialTextView = row.findViewById(R.id.rowDesc)
        val toggle: MaterialSwitch = row.findViewById(R.id.rowSwitch)

        titleView.setText(titleRes)
        descView.setText(descRes)
        row.setOnClickListener {
            if (toggle.isEnabled) {
                toggle.toggle()
            }
        }
        toggleContainer.addView(row)
        return toggle
    }

    private fun bindInteractions() {
        refreshButton.setOnClickListener { model.refresh() }

        zramChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val algo =
                when (checkedIds.first()) {
                    R.id.chipZramLz4 -> "lz4"
                    R.id.chipZramZstd -> "zstd"
                    R.id.chipZramLzo -> "lzo"
                    R.id.chipZramLzoRle -> "lzo-rle"
                    R.id.chipZramKeep -> "keep"
                    else -> return@setOnCheckedStateChangeListener
                }
            if (algo != currentConfig.zramAlgo) {
                model.save(currentConfig.copy(zramAlgo = algo), "zram-change")
            }
        }

        swappinessChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val value = chipIdToSwappiness(checkedIds.first())
            if (value >= 0 && value != currentConfig.vmSwappiness) {
                model.save(currentConfig.copy(vmSwappiness = value), "vm-swappiness")
            }
        }

        vfsChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val value = chipIdToVfsPressure(checkedIds.first())
            if (value >= 0 && value != currentConfig.vmVfsCachePressure) {
                model.save(currentConfig.copy(vmVfsCachePressure = value), "vm-vfs")
            }
        }

        cachedChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val value = chipIdToMaxCached(checkedIds.first())
            if (value >= 0 && value != currentConfig.maxCachedProcesses) {
                model.save(currentConfig.copy(maxCachedProcesses = value), "max-cached")
            }
        }

        emptyTimeChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val millis = emptyTimeChoices[checkedIds.first()] ?: return@setOnCheckedStateChangeListener
            if (millis != currentConfig.maxEmptyTimeMillis) {
                model.save(currentConfig.copy(maxEmptyTimeMillis = millis), "max-empty-time")
            }
        }

        switchThpMadvise.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.thpMadvise) return@setOnCheckedChangeListener
            model.save(currentConfig.copy(thpMadvise = isChecked), "toggle-thp")
        }

        switchPageClusterZero.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.vmPageClusterZero) {
                return@setOnCheckedChangeListener
            }
            model.save(
                currentConfig.copy(vmPageClusterZero = isChecked),
                "toggle-page-cluster",
            )
        }

        switchDisableBgTracing.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.disableBgTracing) {
                return@setOnCheckedChangeListener
            }
            model.save(
                currentConfig.copy(disableBgTracing = isChecked),
                "toggle-tracing",
            )
        }

        switchRamOnlyZram.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.ramOnlyZram) {
                return@setOnCheckedChangeListener
            }
            model.save(
                currentConfig.copy(ramOnlyZram = isChecked),
                "toggle-ram-only-zram",
            )
        }

        reapplyButton.setOnClickListener { model.reapply() }
        dropSlabButton.setOnClickListener { model.dropSlab() }
        restoreButton.setOnClickListener { model.restore() }
    }

    private fun renderState(state: MemoryDietViewModel.State) {
        val snapshot = state.snapshot
        currentConfig = snapshot.config
        val busy = state.operation != null
        val action = MemoryDietViewModel.moduleAction(snapshot)
        val legacyModule = snapshot.moduleInstalled && !snapshot.supportsEmptyTime
        val notice = state.notice
        val message = notice?.let { noticeMessage(it, legacyModule) }
        val version = BuildConfig.BUNDLED_MODULE_VERSION_NAME
        val problem = state.error
        when {
            busy -> {
                applyStatusCardTone(
                    MaterialR.attr.colorSecondaryContainer,
                    MaterialR.attr.colorOnSecondaryContainer,
                    R.drawable.ic_sync,
                )
                statusTitle.setText(R.string.status_loading_title)
                statusMessage.text = when (state.operation) {
                    Operation.INSTALL -> getString(R.string.status_module_installing, version)
                    Operation.UPDATE -> getString(R.string.status_module_updating, version)
                    Operation.APPLY -> getString(R.string.msg_applying)
                    Operation.DROP_SLAB -> getString(
                        if (legacyModule) R.string.msg_dropping_slab_legacy else R.string.msg_dropping_slab,
                    )
                    Operation.RESTORE -> getString(R.string.msg_restoring)
                    else -> getString(R.string.status_loading_msg)
                }
            }
            problem != null -> {
                applyStatusCardTone(
                    MaterialR.attr.colorErrorContainer,
                    MaterialR.attr.colorOnErrorContainer,
                    R.drawable.ic_error,
                )
                statusTitle.setText(
                    when (problem) {
                        SnapshotError.NO_ROOT -> R.string.status_no_root_title
                        SnapshotError.TIMEOUT -> R.string.status_timeout_title
                        SnapshotError.FAILED -> R.string.status_read_failed_title
                    },
                )
                statusMessage.setText(
                    when {
                        problem == SnapshotError.NO_ROOT -> R.string.status_no_root_msg
                        snapshot.hasRoot -> R.string.status_stale_msg
                        else -> R.string.status_retry_msg
                    },
                )
            }
            snapshot.removalPending -> showWarning(R.string.status_removing_title, R.string.status_removing_msg)
            !snapshot.moduleInstalled -> showWarning(R.string.status_no_module_title, R.string.status_no_module_msg)
            snapshot.moduleDisabled -> showWarning(R.string.status_disabled_title, R.string.status_disabled_msg)
            !snapshot.canApply -> showWarning(R.string.status_update_title, R.string.status_update_msg)
            state.needsAttention -> {
                applyStatusCardTone(
                    MaterialR.attr.colorTertiaryContainer,
                    MaterialR.attr.colorOnTertiaryContainer,
                    R.drawable.ic_warning,
                )
                statusTitle.setText(R.string.status_check_result)
                statusMessage.text = message
            }
            else -> {
                applyStatusCardTone(
                    MaterialR.attr.colorPrimaryContainer,
                    MaterialR.attr.colorOnPrimaryContainer,
                    R.drawable.ic_check_circle,
                )
                statusTitle.setText(R.string.status_active_title)
                statusMessage.text = message ?: getString(R.string.status_active_msg)
            }
        }

        statusProgress.visibility = if (busy) View.VISIBLE else View.GONE
        refreshButton.isEnabled = !busy
        if (busy || problem != null || action == BundledModuleAction.NONE) {
            moduleActionButton.visibility = View.GONE
        } else {
            val isUpdate = action == BundledModuleAction.UPDATE
            val label = if (isUpdate) R.string.btn_module_update else R.string.btn_module_install
            moduleActionButton.text = getString(label, version)
            moduleActionButton.setOnClickListener { model.install(isUpdate) }
            moduleActionButton.visibility = View.VISIBLE
        }
        renderMetrics(snapshot)
        renderControls(snapshot)
        dropSlabButton.setText(if (legacyModule) R.string.btn_drop_slab_legacy else R.string.btn_drop_slab)
        updateControlsEnabled(state.canApply, snapshot)
        logText.text = snapshot.lastApplyLog.ifEmpty { getString(R.string.log_empty) }
        if (notice != null && message != null && model.shouldNotify(notice)) showSnack(message)
    }

    private fun showWarning(title: Int, message: Int) {
        applyStatusCardTone(
            MaterialR.attr.colorTertiaryContainer,
            MaterialR.attr.colorOnTertiaryContainer,
            R.drawable.ic_warning,
        )
        statusTitle.setText(title)
        statusMessage.setText(message)
    }

    private fun noticeMessage(notice: Notice, legacyModule: Boolean): String =
        when (notice) {
            is Notice.Installed -> {
                val result = notice.result
                val apply = result.apply
                if (!result.install.isSuccess || apply == null) {
                    val message = if (notice.update) R.string.msg_module_update_failed else R.string.msg_module_install_failed
                    getString(message, result.install.errorSummary().substringAfterLast('\n'))
                } else if (!apply.success) {
                    getString(R.string.msg_module_apply_failed, applyMessage(apply))
                } else {
                    val message = if (notice.update) R.string.msg_module_updated else R.string.msg_module_installed
                    val installed = getString(message, BuildConfig.BUNDLED_MODULE_VERSION_NAME)
                    "$installed\n${applyMessage(apply)}"
                }
            }
            is Notice.Applied -> applyMessage(notice.result)
            is Notice.Restored -> getString(
                when {
                    !notice.result.isSuccess -> R.string.msg_restore_failed
                    legacyModule -> R.string.msg_restored_legacy
                    else -> R.string.msg_restored
                },
            )
            is Notice.Dropped -> {
                val result = notice.result
                val afterMb = result.afterKb / 1024L
                when {
                    !result.success -> getString(R.string.msg_apply_failed, result.error)
                    result.zramFreedKb > 0L -> getString(
                        R.string.msg_slab_zram_freed,
                        formatReclaimedKb(result.freedKb),
                        formatReclaimedKb(result.zramFreedKb),
                    )
                    result.freedKb > 0L -> getString(R.string.msg_slab_freed, formatReclaimedKb(result.freedKb), afterMb)
                    else -> getString(R.string.msg_slab_no_change, afterMb)
                }
            }
        }

    private fun applyMessage(result: MemoryDietRepository.ApplyResult): String {
        if (result.command.timedOut) return getString(R.string.msg_apply_timeout)
        if (!result.command.isSuccess && result.zram != ZramResult.FAILED && !result.cacheFailed && !result.emptyTimeFailed) {
            return getString(R.string.msg_apply_failed, result.command.errorSummary())
        }
        val zramMessage = when (result.zram) {
            ZramResult.APPLIED -> R.string.msg_zram_applied
            ZramResult.DEFERRED -> R.string.msg_zram_deferred
            ZramResult.UNSUPPORTED -> R.string.msg_zram_unsupported
            ZramResult.FAILED -> R.string.msg_zram_failed
            ZramResult.UNCHANGED -> R.string.msg_zram_unchanged
            ZramResult.UNKNOWN -> R.string.msg_zram_unknown
        }
        return listOfNotNull(
            when {
                result.cacheFailed -> getString(R.string.msg_cache_failed)
                result.cacheReverted -> getString(R.string.msg_cached_reverted)
                else -> null
            },
            if (result.emptyTimeFailed) getString(R.string.msg_empty_time_failed) else null,
            getString(zramMessage),
        ).joinToString("\n")
    }

    private fun renderMetrics(snapshot: MemoryDietRepository.DeviceSnapshot) {
        val unknown = getString(R.string.value_unknown)
        if (!snapshot.hasRoot) {
            metricModule.text = unknown
            metricMemAvail.text = unknown
            metricZram.text = unknown
            metricSlab.text = unknown
            metricVm.text = unknown
            metricCachedTrace.text = unknown
            return
        }

        metricModule.text =
            when {
                snapshot.removalPending -> getString(R.string.status_removing_title)
                !snapshot.moduleInstalled -> getString(R.string.value_not_installed)
                snapshot.moduleDisabled -> getString(R.string.value_disabled)
                else -> {
                    val ver = snapshot.moduleVersion.ifEmpty { unknown }
                    "$ver · ${getString(R.string.value_active_suffix)}"
                }
            }

        metricMemAvail.text =
            if (snapshot.memTotalKb > 0L) {
                val availGb = snapshot.memAvailableKb / (1024.0 * 1024.0)
                val totalGb = snapshot.memTotalKb / (1024.0 * 1024.0)
                String.format(Locale.US, "%.2f / %.2f GB", availGb, totalGb)
            } else {
                unknown
            }

        metricZram.text =
            if (snapshot.zramActiveAlgo.isNotEmpty()) {
                val memMb = snapshot.zramMemUsedBytes / (1024L * 1024L)
                val ratio = snapshot.zramRatio()
                if (ratio > 0.0) {
                    String.format(Locale.US, "%s / %.2fx / %d MB", snapshot.zramActiveAlgo, ratio, memMb)
                } else {
                    String.format(Locale.US, "%s / %d MB", snapshot.zramActiveAlgo, memMb)
                }
            } else {
                unknown
            }

        val slabMb = snapshot.slabKb / 1024L
        val ptMb = snapshot.pageTablesKb / 1024L
        val thp = snapshot.liveThpMode.ifEmpty { unknown }
        metricSlab.text = String.format(Locale.US, "%d MB / %d MB / %s", slabMb, ptMb, thp)

        metricVm.text =
            if (
                snapshot.liveSwappiness >= 0 &&
                snapshot.liveVfsCachePressure >= 0 &&
                snapshot.livePageCluster >= 0
            ) {
                String.format(
                    Locale.US,
                    "%d / %d / %d",
                    snapshot.liveSwappiness,
                    snapshot.liveVfsCachePressure,
                    snapshot.livePageCluster,
                )
            } else {
                unknown
            }

        val cachedText = snapshot.liveMaxCached.ifEmpty { unknown }
        val emptyText = snapshot.liveMaxEmpty
        val emptyTime = snapshot.liveMaxEmptyTimeMillis.toLongOrNull()?.let(::formatEmptyTime) ?: unknown
        val traceRunning = snapshot.liveTracedState.equals("running", ignoreCase = true)
        val traceText = getString(if (traceRunning) R.string.trace_running else R.string.trace_stopped)
        metricCachedTrace.text =
            if (emptyText.isNotEmpty()) {
                getString(R.string.cached_empty_trace, cachedText, emptyText, emptyTime, traceText)
            } else {
                getString(R.string.cached_trace, cachedText, emptyTime, traceText)
            }
    }

    private fun renderControls(snapshot: MemoryDietRepository.DeviceSnapshot) {
        bindingUi = true
        try {
            val cfg = snapshot.config
            val zramId =
                when (cfg.zramAlgo) {
                    "lz4" -> R.id.chipZramLz4
                    "zstd" -> R.id.chipZramZstd
                    "lzo" -> R.id.chipZramLzo
                    "lzo-rle" -> R.id.chipZramLzoRle
                    else -> R.id.chipZramKeep
                }
            zramChipGroup.check(zramId)

            selectChipIfPresent(swappinessChipGroup, swappinessToChipId(cfg.vmSwappiness))
            selectChipIfPresent(vfsChipGroup, vfsPressureToChipId(cfg.vmVfsCachePressure))
            selectChipIfPresent(cachedChipGroup, maxCachedToChipId(cfg.maxCachedProcesses))
            val emptyTimeId = emptyTimeChoices.entries.firstOrNull { it.value == cfg.maxEmptyTimeMillis }?.key
            selectChipIfPresent(emptyTimeChipGroup, emptyTimeId ?: View.NO_ID)

            switchThpMadvise.isChecked = cfg.thpMadvise
            switchPageClusterZero.isChecked = cfg.vmPageClusterZero
            switchDisableBgTracing.isChecked = cfg.disableBgTracing
            switchRamOnlyZram.isChecked = cfg.ramOnlyZram
        } finally {
            bindingUi = false
        }
    }

    private fun selectChipIfPresent(group: ChipGroup, chipId: Int) {
        if (chipId != View.NO_ID) {
            group.check(chipId)
        } else {
            group.clearCheck()
        }
    }

    private fun updateControlsEnabled(ready: Boolean, snapshot: MemoryDietRepository.DeviceSnapshot) {
        val supported = snapshot.zramSupportedAlgos
        chipZramLz4.isEnabled = ready && MemoryDietConfig.supportsZramChoice("lz4", supported)
        chipZramZstd.isEnabled = ready && MemoryDietConfig.supportsZramChoice("zstd", supported)
        chipZramLzo.isEnabled = ready && MemoryDietConfig.supportsZramChoice("lzo", supported)
        chipZramLzoRle.isEnabled = ready && MemoryDietConfig.supportsZramChoice("lzo-rle", supported)
        chipZramKeep.isEnabled = ready
        restoreButton.isEnabled = ready

        setChipGroupEnabled(swappinessChipGroup, ready)
        setChipGroupEnabled(vfsChipGroup, ready)
        setChipGroupEnabled(cachedChipGroup, ready)
        setChipGroupEnabled(emptyTimeChipGroup, ready && snapshot.supportsEmptyTime)

        switchThpMadvise.isEnabled = ready
        switchPageClusterZero.isEnabled = ready
        switchDisableBgTracing.isEnabled = ready
        switchRamOnlyZram.isEnabled = ready

        reapplyButton.isEnabled = ready
        dropSlabButton.isEnabled = ready
    }

    private fun setChipGroupEnabled(group: ChipGroup, enabled: Boolean) {
        for (i in 0 until group.childCount) {
            group.getChildAt(i).isEnabled = enabled
        }
    }

    private fun applyStatusCardTone(bgAttr: Int, fgAttr: Int, iconRes: Int) {
        val bgColor = resolveThemeColor(bgAttr)
        val fgColor = resolveThemeColor(fgAttr)
        statusCard.setCardBackgroundColor(bgColor)
        statusIcon.setImageResource(iconRes)
        statusIcon.imageTintList = ColorStateList.valueOf(fgColor)
        statusLabel.setTextColor(fgColor)
        statusTitle.setTextColor(fgColor)
        statusMessage.setTextColor(fgColor)
        refreshButton.setTextColor(fgColor)
    }

    private fun resolveThemeColor(attrRes: Int): Int {
        val tv = TypedValue()
        theme.resolveAttribute(attrRes, tv, true)
        return tv.data
    }

    private fun showSnack(text: String) {
        Snackbar.make(rootView, text, Snackbar.LENGTH_LONG)
            .setTextMaxLines(5)
            .setAnchorView(actionDock)
            .show()
    }

    companion object {
        private val emptyTimeChoices = mapOf(
            R.id.chipEmptyStock to 0L,
            R.id.chipEmpty30m to 1_800_000L,
            R.id.chipEmpty6h to 21_600_000L,
            R.id.chipEmpty1d to 86_400_000L,
            R.id.chipEmpty2d to 172_800_000L,
            R.id.chipEmpty7d to 604_800_000L,
        )

        private fun swappinessToChipId(value: Int): Int =
            when (value) {
                40 -> R.id.chipSwap40
                60 -> R.id.chipSwap60
                80 -> R.id.chipSwap80
                100 -> R.id.chipSwap100
                else -> View.NO_ID
            }

        private fun chipIdToSwappiness(id: Int): Int =
            when (id) {
                R.id.chipSwap40 -> 40
                R.id.chipSwap60 -> 60
                R.id.chipSwap80 -> 80
                R.id.chipSwap100 -> 100
                else -> -1
            }

        private fun vfsPressureToChipId(value: Int): Int =
            when (value) {
                100 -> R.id.chipVfs100
                130 -> R.id.chipVfs130
                150 -> R.id.chipVfs150
                180 -> R.id.chipVfs180
                else -> View.NO_ID
            }

        private fun chipIdToVfsPressure(id: Int): Int =
            when (id) {
                R.id.chipVfs100 -> 100
                R.id.chipVfs130 -> 130
                R.id.chipVfs150 -> 150
                R.id.chipVfs180 -> 180
                else -> -1
            }

        private fun maxCachedToChipId(value: Int): Int =
            when (value) {
                0 -> R.id.chipCachedStock
                64 -> R.id.chipCached64
                96 -> R.id.chipCached96
                128 -> R.id.chipCached128
                256 -> R.id.chipCached256
                else -> View.NO_ID
            }

        private fun chipIdToMaxCached(id: Int): Int =
            when (id) {
                R.id.chipCachedStock -> 0
                R.id.chipCached64 -> 64
                R.id.chipCached96 -> 96
                R.id.chipCached128 -> 128
                R.id.chipCached256 -> 256
                else -> -1
            }
    }
}

internal fun formatEmptyTime(millis: Long): String {
    val (unit, suffix) = when {
        millis >= 86_400_000L -> 86_400_000L to "d"
        millis >= 3_600_000L -> 3_600_000L to "h"
        millis >= 60_000L -> 60_000L to "m"
        millis >= 1_000L -> 1_000L to "s"
        else -> return "${millis}ms"
    }
    return String.format(Locale.US, "%.1f", millis.toDouble() / unit).removeSuffix(".0") + suffix
}

internal fun formatReclaimedKb(kb: Long): String =
    if (kb in 1L..1023L) "$kb KB" else "${kb.coerceAtLeast(0L) / 1024L} MB"

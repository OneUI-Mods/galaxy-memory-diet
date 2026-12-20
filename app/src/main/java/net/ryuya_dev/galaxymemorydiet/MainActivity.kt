package net.ryuya_dev.galaxymemorydiet

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Galaxy Memory Diet のメイン管理画面。
 * メモリ・ZRAM・VM のライブ状態を表示し、設定変更を即時反映・永続化する。
 */
class MainActivity : AppCompatActivity() {

    private val repository = MemoryDietRepository()
    private val mainHandler = Handler(Looper.getMainLooper())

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
    private lateinit var chipZramLzoRle: Chip
    private lateinit var chipZramKeep: Chip

    private lateinit var swappinessChipGroup: ChipGroup
    private lateinit var vfsChipGroup: ChipGroup
    private lateinit var cachedChipGroup: ChipGroup

    private lateinit var toggleContainer: LinearLayout
    private lateinit var switchThpMadvise: MaterialSwitch
    private lateinit var switchPageClusterZero: MaterialSwitch
    private lateinit var switchDisableBgTracing: MaterialSwitch
    private lateinit var switchRamOnlyZram: MaterialSwitch

    private lateinit var logText: MaterialTextView
    private lateinit var reapplyButton: MaterialButton
    private lateinit var dropSlabButton: MaterialButton

    private var currentConfig: MemoryDietConfig = MemoryDietConfig.defaults()
    private var lastSnapshot: MemoryDietRepository.DeviceSnapshot? = null
    private var bindingUi: Boolean = false
    private var busy: Boolean = false
    private var autoUpdateAttempted: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        if (isMaterialYouEnabled(this)) DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        autoUpdateAttempted = savedInstanceState?.getBoolean(STATE_AUTO_UPDATE_ATTEMPTED) ?: false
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
        bindInteractions()
        refreshSnapshot(userTriggered = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_AUTO_UPDATE_ATTEMPTED, autoUpdateAttempted)
        super.onSaveInstanceState(outState)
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
        chipZramLzoRle = findViewById(R.id.chipZramLzoRle)
        chipZramKeep = findViewById(R.id.chipZramKeep)

        swappinessChipGroup = findViewById(R.id.swappinessChipGroup)
        vfsChipGroup = findViewById(R.id.vfsChipGroup)
        cachedChipGroup = findViewById(R.id.cachedChipGroup)

        toggleContainer = findViewById(R.id.toggleContainer)
        logText = findViewById(R.id.logText)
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
        refreshButton.setOnClickListener { refreshSnapshot(userTriggered = true) }

        zramChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val algo =
                when (checkedIds.first()) {
                    R.id.chipZramLz4 -> "lz4"
                    R.id.chipZramZstd -> "zstd"
                    R.id.chipZramLzoRle -> "lzo-rle"
                    R.id.chipZramKeep -> "keep"
                    else -> return@setOnCheckedStateChangeListener
                }
            if (algo != currentConfig.zramAlgo) {
                applyUpdatedConfig(currentConfig.copy(zramAlgo = algo), "zram-change")
            }
        }

        swappinessChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val value = chipIdToSwappiness(checkedIds.first())
            if (value >= 0 && value != currentConfig.vmSwappiness) {
                applyUpdatedConfig(currentConfig.copy(vmSwappiness = value), "vm-swappiness")
            }
        }

        vfsChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val value = chipIdToVfsPressure(checkedIds.first())
            if (value >= 0 && value != currentConfig.vmVfsCachePressure) {
                applyUpdatedConfig(currentConfig.copy(vmVfsCachePressure = value), "vm-vfs")
            }
        }

        cachedChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (bindingUi || checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val value = chipIdToMaxCached(checkedIds.first())
            if (value >= 0 && value != currentConfig.maxCachedProcesses) {
                applyUpdatedConfig(currentConfig.copy(maxCachedProcesses = value), "max-cached")
            }
        }

        switchThpMadvise.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.thpMadvise) return@setOnCheckedChangeListener
            applyUpdatedConfig(currentConfig.copy(thpMadvise = isChecked), "toggle-thp")
        }

        switchPageClusterZero.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.vmPageClusterZero) {
                return@setOnCheckedChangeListener
            }
            applyUpdatedConfig(
                currentConfig.copy(vmPageClusterZero = isChecked),
                "toggle-page-cluster",
            )
        }

        switchDisableBgTracing.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.disableBgTracing) {
                return@setOnCheckedChangeListener
            }
            applyUpdatedConfig(
                currentConfig.copy(disableBgTracing = isChecked),
                "toggle-tracing",
            )
        }

        switchRamOnlyZram.setOnCheckedChangeListener { _, isChecked ->
            if (bindingUi || isChecked == currentConfig.ramOnlyZram) {
                return@setOnCheckedChangeListener
            }
            applyUpdatedConfig(
                currentConfig.copy(ramOnlyZram = isChecked),
                "toggle-ram-only-zram",
            )
        }

        reapplyButton.setOnClickListener { runReapply() }
        dropSlabButton.setOnClickListener { runDropSlab() }
    }

    private fun refreshSnapshot(userTriggered: Boolean) {
        if (busy) return
        setBusy(
            isBusy = true,
            tempTitle = getString(R.string.status_loading_title),
            tempMsg = getString(R.string.status_loading_msg),
        )
        executor.execute {
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                val action = renderSnapshot(snapshot)
                if (action == BundledModuleAction.UPDATE && !autoUpdateAttempted) {
                    autoUpdateAttempted = true
                    runInstallOrUpdateModule(isUpdate = true)
                } else if (userTriggered && snapshot.hasRoot && snapshot.moduleInstalled && !snapshot.moduleDisabled) {
                    showSnack(getString(R.string.status_active_title))
                }
            }
        }
    }

    private fun runInstallOrUpdateModule(isUpdate: Boolean) {
        if (busy) return
        val previous = lastSnapshot ?: return
        val version = BuildConfig.BUNDLED_MODULE_VERSION_NAME
        val progress = if (isUpdate) R.string.status_module_updating else R.string.status_module_installing
        moduleActionButton.visibility = View.GONE
        setBusy(isBusy = true, tempMsg = getString(progress, version))
        executor.execute {
            val result = repository.installBundledModule(applicationContext)
            // 失敗時は再試行ボタンを維持し、成功時は更新先の状態と適用ログを読み直す。
            val snapshot = if (result.isSuccess) repository.loadSnapshot() else previous
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                renderSnapshot(snapshot)
                if (result.isSuccess) {
                    val message = if (isUpdate) R.string.msg_module_updated else R.string.msg_module_installed
                    showSnack(getString(message, version))
                } else {
                    val message = if (isUpdate) R.string.msg_module_update_failed else R.string.msg_module_install_failed
                    showSnack(getString(message, result.errorSummary().substringAfterLast('\n')))
                }
            }
        }
    }

    private fun applyUpdatedConfig(updated: MemoryDietConfig, reason: String) {
        if (busy) return
        setBusy(isBusy = true, tempMsg = getString(R.string.msg_applying))
        executor.execute {
            val applyResult = repository.saveAndApply(updated, reason)
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                renderSnapshot(snapshot)
                if (applyResult.isSuccess) {
                    showApplyResult(snapshot.lastApplyLog, reason == "zram-change")
                } else {
                    showSnack(getString(R.string.msg_apply_failed, applyResult.errorSummary()))
                }
            }
        }
    }

    private fun runReapply() {
        if (busy) return
        setBusy(isBusy = true, tempMsg = getString(R.string.msg_applying))
        executor.execute {
            val result = repository.reapplyNow()
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                renderSnapshot(snapshot)
                if (result.isSuccess) {
                    showApplyResult(snapshot.lastApplyLog)
                } else {
                    showSnack(getString(R.string.msg_apply_failed, result.errorSummary()))
                }
            }
        }
    }

    private fun showApplyResult(log: String, zramChanged: Boolean = false) {
        val message = when {
            zramChanged && log.contains("enable ram_only_zram") -> R.string.msg_applied_zram_next_boot
            log.contains("max_cached_processes: auto-reverted to stock") -> R.string.msg_cached_reverted
            else -> R.string.msg_applied
        }
        showSnack(getString(message))
    }

    private fun runDropSlab() {
        if (busy) return
        setBusy(isBusy = true, tempMsg = getString(R.string.msg_dropping_slab))
        executor.execute {
            val dropResult = repository.dropSlab()
            val snapshot = repository.loadSnapshot()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                renderSnapshot(snapshot)
                if (!dropResult.success) {
                    showSnack(getString(R.string.msg_apply_failed, dropResult.error))
                } else {
                    val freedMb = dropResult.freedKb / 1024L
                    val afterMb = dropResult.afterKb / 1024L
                    if (freedMb > 0L) {
                        showSnack(getString(R.string.msg_slab_freed, freedMb, afterMb))
                    } else {
                        showSnack(getString(R.string.msg_slab_no_change, afterMb))
                    }
                }
            }
        }
    }

    private fun setBusy(isBusy: Boolean, tempTitle: String? = null, tempMsg: String? = null) {
        busy = isBusy
        statusProgress.visibility = if (isBusy) View.VISIBLE else View.GONE
        tempTitle?.let { statusTitle.text = it }
        tempMsg?.let { statusMessage.text = it }
        refreshButton.isEnabled = !isBusy
        moduleActionButton.isEnabled = !isBusy
        updateControlsEnabled()
    }

    private fun renderSnapshot(snapshot: MemoryDietRepository.DeviceSnapshot): BundledModuleAction {
        lastSnapshot = snapshot
        currentConfig = snapshot.config
        val action = MemoryDietRepository.determineBundledModuleAction(
            snapshot,
            BuildConfig.BUNDLED_MODULE_VERSION_CODE,
        )
        when {
            !snapshot.hasRoot -> {
                applyStatusCardTone(
                    MaterialR.attr.colorErrorContainer,
                    MaterialR.attr.colorOnErrorContainer,
                    R.drawable.ic_error,
                )
                statusTitle.setText(R.string.status_no_root_title)
                statusMessage.setText(R.string.status_no_root_msg)
            }
            !snapshot.moduleInstalled -> {
                applyStatusCardTone(
                    MaterialR.attr.colorTertiaryContainer,
                    MaterialR.attr.colorOnTertiaryContainer,
                    R.drawable.ic_warning,
                )
                statusTitle.setText(R.string.status_no_module_title)
                statusMessage.setText(R.string.status_no_module_msg)
            }
            snapshot.moduleDisabled -> {
                applyStatusCardTone(
                    MaterialR.attr.colorTertiaryContainer,
                    MaterialR.attr.colorOnTertiaryContainer,
                    R.drawable.ic_warning,
                )
                statusTitle.setText(R.string.status_disabled_title)
                statusMessage.setText(R.string.status_disabled_msg)
            }
            else -> {
                applyStatusCardTone(
                    MaterialR.attr.colorPrimaryContainer,
                    MaterialR.attr.colorOnPrimaryContainer,
                    R.drawable.ic_check_circle,
                )
                statusTitle.setText(R.string.status_active_title)
                statusMessage.setText(R.string.status_active_msg)
            }
        }

        if (action == BundledModuleAction.NONE) {
            moduleActionButton.visibility = View.GONE
        } else {
            val isUpdate = action == BundledModuleAction.UPDATE
            val label = if (isUpdate) R.string.btn_module_update else R.string.btn_module_install
            moduleActionButton.text = getString(label, BuildConfig.BUNDLED_MODULE_VERSION_NAME)
            moduleActionButton.setOnClickListener { runInstallOrUpdateModule(isUpdate) }
            moduleActionButton.visibility = View.VISIBLE
        }
        renderMetrics(snapshot)
        renderControls(snapshot)
        logText.text = snapshot.lastApplyLog.ifEmpty { getString(R.string.log_empty) }
        setBusy(isBusy = false)
        return action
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
        val traceRunning = snapshot.liveTracedState.equals("running", ignoreCase = true)
        val traceText = getString(if (traceRunning) R.string.trace_running else R.string.trace_stopped)
        metricCachedTrace.text =
            if (emptyText.isNotEmpty()) {
                getString(R.string.cached_empty_trace, cachedText, emptyText, traceText)
            } else {
                getString(R.string.cached_trace, cachedText, traceText)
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
                    "lzo-rle" -> R.id.chipZramLzoRle
                    else -> R.id.chipZramKeep
                }
            zramChipGroup.check(zramId)

            selectChipIfPresent(swappinessChipGroup, swappinessToChipId(cfg.vmSwappiness))
            selectChipIfPresent(vfsChipGroup, vfsPressureToChipId(cfg.vmVfsCachePressure))
            selectChipIfPresent(cachedChipGroup, maxCachedToChipId(cfg.maxCachedProcesses))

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

    private fun updateControlsEnabled() {
        val snap = lastSnapshot
        val ready = !busy && snap != null && snap.hasRoot && snap.moduleInstalled && !snap.moduleDisabled
        val supported = snap?.zramSupportedAlgos.orEmpty()
        val hasSupportInfo = supported.isNotEmpty()

        chipZramLz4.isEnabled = ready && (!hasSupportInfo || "lz4" in supported)
        chipZramZstd.isEnabled = ready && (!hasSupportInfo || "zstd" in supported)
        chipZramLzoRle.isEnabled = ready && (!hasSupportInfo || "lzo-rle" in supported)
        chipZramKeep.isEnabled = ready

        setChipGroupEnabled(swappinessChipGroup, ready)
        setChipGroupEnabled(vfsChipGroup, ready)
        setChipGroupEnabled(cachedChipGroup, ready)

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
        Snackbar.make(rootView, text, Snackbar.LENGTH_SHORT)
            .setAnchorView(actionDock)
            .show()
    }

    companion object {
        private const val STATE_AUTO_UPDATE_ATTEMPTED = "autoUpdateAttempted"

        // 画面再生成時も導入処理を中断せず、新しい画面の状態取得をその後に行う。
        private val executor = Executors.newSingleThreadExecutor()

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

package net.ryuya_dev.galaxymemorydiet;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textview.MaterialTextView;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Galaxy Memory Diet のメイン管理画面。
 * メモリ・ZRAM・VM のライブ状態を表示し、設定変更を即時反映・永続化する。
 */
public class MainActivity extends AppCompatActivity {

    private final MemoryDietRepository repository = new MemoryDietRepository();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private View rootView;
    private View contentContainer;
    private View actionDock;

    private MaterialTextView appVersionView;
    private MaterialCardView statusCard;
    private ImageView statusIcon;
    private MaterialTextView statusLabel;
    private MaterialButton refreshButton;
    private MaterialTextView statusTitle;
    private MaterialTextView statusMessage;
    private LinearProgressIndicator statusProgress;

    private MaterialTextView metricModule;
    private MaterialTextView metricMemAvail;
    private MaterialTextView metricZram;
    private MaterialTextView metricSlab;
    private MaterialTextView metricVm;
    private MaterialTextView metricCachedTrace;

    private ChipGroup zramChipGroup;
    private Chip chipZramLz4;
    private Chip chipZramZstd;
    private Chip chipZramLzoRle;
    private Chip chipZramKeep;

    private ChipGroup swappinessChipGroup;
    private ChipGroup vfsChipGroup;
    private ChipGroup cachedChipGroup;

    private LinearLayout toggleContainer;
    private MaterialSwitch switchThpMadvise;
    private MaterialSwitch switchPageClusterZero;
    private MaterialSwitch switchDisableBgTracing;

    private MaterialTextView logText;
    private MaterialButton reapplyButton;
    private MaterialButton dropSlabButton;

    private MemoryDietConfig currentConfig = MemoryDietConfig.defaults();
    private MemoryDietRepository.DeviceSnapshot lastSnapshot;
    private boolean bindingUi = false;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        DynamicColors.applyToActivityIfAvailable(this);
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);

        bindViews();
        setupEdgeToEdgeInsets();
        setupAppVersion();
        buildToggleRows();
        bindInteractions();
        refreshSnapshot(false);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private void bindViews() {
        rootView = findViewById(R.id.root);
        contentContainer = findViewById(R.id.contentContainer);
        actionDock = findViewById(R.id.actionDock);

        appVersionView = findViewById(R.id.appVersion);
        statusCard = findViewById(R.id.statusCard);
        statusIcon = findViewById(R.id.statusIcon);
        statusLabel = findViewById(R.id.statusLabel);
        refreshButton = findViewById(R.id.refreshButton);
        statusTitle = findViewById(R.id.statusTitle);
        statusMessage = findViewById(R.id.statusMessage);
        statusProgress = findViewById(R.id.statusProgress);

        metricModule = findViewById(R.id.metricModule);
        metricMemAvail = findViewById(R.id.metricMemAvail);
        metricZram = findViewById(R.id.metricZram);
        metricSlab = findViewById(R.id.metricSlab);
        metricVm = findViewById(R.id.metricVm);
        metricCachedTrace = findViewById(R.id.metricCachedTrace);

        zramChipGroup = findViewById(R.id.zramChipGroup);
        chipZramLz4 = findViewById(R.id.chipZramLz4);
        chipZramZstd = findViewById(R.id.chipZramZstd);
        chipZramLzoRle = findViewById(R.id.chipZramLzoRle);
        chipZramKeep = findViewById(R.id.chipZramKeep);

        swappinessChipGroup = findViewById(R.id.swappinessChipGroup);
        vfsChipGroup = findViewById(R.id.vfsChipGroup);
        cachedChipGroup = findViewById(R.id.cachedChipGroup);

        toggleContainer = findViewById(R.id.toggleContainer);
        logText = findViewById(R.id.logText);
        reapplyButton = findViewById(R.id.reapplyButton);
        dropSlabButton = findViewById(R.id.dropSlabButton);
    }

    private void setupEdgeToEdgeInsets() {
        final int baseTop = contentContainer.getPaddingTop();
        final int baseBottom = actionDock.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            contentContainer.setPadding(
                    contentContainer.getPaddingLeft(),
                    baseTop + bars.top,
                    contentContainer.getPaddingRight(),
                    contentContainer.getPaddingBottom()
            );
            actionDock.setPadding(
                    actionDock.getPaddingLeft(),
                    actionDock.getPaddingTop(),
                    actionDock.getPaddingRight(),
                    baseBottom + bars.bottom
            );
            return insets;
        });
    }

    private void setupAppVersion() {
        String version = "v1.0.0";
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (info.versionName != null && !info.versionName.isEmpty()) {
                version = "v" + info.versionName;
            }
        } catch (PackageManager.NameNotFoundException ignored) {
            // 既定表記を維持する
        }
        appVersionView.setText(version);
    }

    private void buildToggleRows() {
        toggleContainer.removeAllViews();
        switchThpMadvise = addToggleRow(R.string.feat_thp_title, R.string.feat_thp_desc);
        switchPageClusterZero = addToggleRow(R.string.feat_page_cluster_title, R.string.feat_page_cluster_desc);
        switchDisableBgTracing = addToggleRow(R.string.feat_no_trace_title, R.string.feat_no_trace_desc);
    }

    private MaterialSwitch addToggleRow(int titleRes, int descRes) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_toggle_row, toggleContainer, false);
        MaterialTextView titleView = row.findViewById(R.id.rowTitle);
        MaterialTextView descView = row.findViewById(R.id.rowDesc);
        MaterialSwitch toggle = row.findViewById(R.id.rowSwitch);

        titleView.setText(titleRes);
        descView.setText(descRes);
        row.setOnClickListener(v -> {
            if (toggle.isEnabled()) {
                toggle.toggle();
            }
        });
        toggleContainer.addView(row);
        return toggle;
    }

    private void bindInteractions() {
        refreshButton.setOnClickListener(v -> refreshSnapshot(true));

        zramChipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (bindingUi || checkedIds.isEmpty()) {
                return;
            }
            int id = checkedIds.get(0);
            String algo;
            if (id == R.id.chipZramLz4) {
                algo = "lz4";
            } else if (id == R.id.chipZramZstd) {
                algo = "zstd";
            } else if (id == R.id.chipZramLzoRle) {
                algo = "lzo-rle";
            } else if (id == R.id.chipZramKeep) {
                algo = "keep";
            } else {
                return;
            }
            if (!algo.equals(currentConfig.zramAlgo)) {
                applyUpdatedConfig(currentConfig.withZramAlgo(algo), "zram-change");
            }
        });

        swappinessChipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (bindingUi || checkedIds.isEmpty()) {
                return;
            }
            int value = chipIdToSwappiness(checkedIds.get(0));
            if (value >= 0 && value != currentConfig.vmSwappiness) {
                applyUpdatedConfig(currentConfig.withVmSwappiness(value), "vm-swappiness");
            }
        });

        vfsChipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (bindingUi || checkedIds.isEmpty()) {
                return;
            }
            int value = chipIdToVfsPressure(checkedIds.get(0));
            if (value >= 0 && value != currentConfig.vmVfsCachePressure) {
                applyUpdatedConfig(currentConfig.withVmVfsCachePressure(value), "vm-vfs");
            }
        });

        cachedChipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (bindingUi || checkedIds.isEmpty()) {
                return;
            }
            int value = chipIdToMaxCached(checkedIds.get(0));
            if (value >= 0 && value != currentConfig.maxCachedProcesses) {
                applyUpdatedConfig(currentConfig.withMaxCachedProcesses(value), "max-cached");
            }
        });

        switchThpMadvise.setOnCheckedChangeListener((btn, isChecked) -> {
            if (bindingUi || isChecked == currentConfig.thpMadvise) {
                return;
            }
            applyUpdatedConfig(currentConfig.withThpMadvise(isChecked), "toggle-thp");
        });

        switchPageClusterZero.setOnCheckedChangeListener((btn, isChecked) -> {
            if (bindingUi || isChecked == currentConfig.vmPageClusterZero) {
                return;
            }
            applyUpdatedConfig(currentConfig.withVmPageClusterZero(isChecked), "toggle-page-cluster");
        });

        switchDisableBgTracing.setOnCheckedChangeListener((btn, isChecked) -> {
            if (bindingUi || isChecked == currentConfig.disableBgTracing) {
                return;
            }
            applyUpdatedConfig(currentConfig.withDisableBgTracing(isChecked), "toggle-tracing");
        });

        reapplyButton.setOnClickListener(v -> runReapply());
        dropSlabButton.setOnClickListener(v -> runDropSlab());
    }

    private void refreshSnapshot(boolean userTriggered) {
        if (busy) {
            return;
        }
        setBusy(true, getString(R.string.status_loading_title), getString(R.string.status_loading_msg));
        executor.execute(() -> {
            MemoryDietRepository.DeviceSnapshot snapshot = repository.loadSnapshot();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                lastSnapshot = snapshot;
                currentConfig = snapshot.config;
                setBusy(false, null, null);
                renderSnapshot(snapshot);
                if (userTriggered && snapshot.hasRoot) {
                    showSnack(getString(R.string.status_active_title));
                }
            });
        });
    }

    private void applyUpdatedConfig(MemoryDietConfig updated, String reason) {
        if (busy) {
            return;
        }
        setBusy(true, null, getString(R.string.msg_applying));
        executor.execute(() -> {
            RootShell.Result applyResult = repository.saveAndApply(updated, reason);
            MemoryDietRepository.DeviceSnapshot snapshot = repository.loadSnapshot();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                lastSnapshot = snapshot;
                currentConfig = snapshot.config;
                setBusy(false, null, null);
                renderSnapshot(snapshot);
                if (applyResult.isSuccess()) {
                    showSnack(getString(R.string.msg_applied));
                } else {
                    showSnack(getString(R.string.msg_apply_failed, applyResult.errorSummary()));
                }
            });
        });
    }

    private void runReapply() {
        if (busy) {
            return;
        }
        setBusy(true, null, getString(R.string.msg_applying));
        executor.execute(() -> {
            RootShell.Result res = repository.reapplyNow();
            MemoryDietRepository.DeviceSnapshot snapshot = repository.loadSnapshot();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                lastSnapshot = snapshot;
                currentConfig = snapshot.config;
                setBusy(false, null, null);
                renderSnapshot(snapshot);
                if (res.isSuccess()) {
                    showSnack(getString(R.string.msg_applied));
                } else {
                    showSnack(getString(R.string.msg_apply_failed, res.errorSummary()));
                }
            });
        });
    }

    private void runDropSlab() {
        if (busy) {
            return;
        }
        setBusy(true, null, getString(R.string.msg_dropping_slab));
        executor.execute(() -> {
            MemoryDietRepository.SlabDropResult dropResult = repository.dropSlab();
            MemoryDietRepository.DeviceSnapshot snapshot = repository.loadSnapshot();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                lastSnapshot = snapshot;
                currentConfig = snapshot.config;
                setBusy(false, null, null);
                renderSnapshot(snapshot);
                if (!dropResult.success) {
                    showSnack(getString(R.string.msg_apply_failed, dropResult.error));
                } else {
                    long freedMb = dropResult.freedKb / 1024L;
                    long afterMb = dropResult.afterKb / 1024L;
                    if (freedMb > 0L) {
                        showSnack(getString(R.string.msg_slab_freed, freedMb, afterMb));
                    } else {
                        showSnack(getString(R.string.msg_slab_no_change, afterMb));
                    }
                }
            });
        });
    }

    private void setBusy(boolean isBusy, String tempTitle, String tempMsg) {
        busy = isBusy;
        statusProgress.setVisibility(isBusy ? View.VISIBLE : View.GONE);
        if (tempTitle != null) {
            statusTitle.setText(tempTitle);
        }
        if (tempMsg != null) {
            statusMessage.setText(tempMsg);
        }
        refreshButton.setEnabled(!isBusy);
        updateControlsEnabled();
    }

    private void renderSnapshot(MemoryDietRepository.DeviceSnapshot snapshot) {
        if (!snapshot.hasRoot) {
            applyStatusCardTone(
                    com.google.android.material.R.attr.colorErrorContainer,
                    com.google.android.material.R.attr.colorOnErrorContainer,
                    R.drawable.ic_error
            );
            statusTitle.setText(R.string.status_no_root_title);
            statusMessage.setText(R.string.status_no_root_msg);
        } else if (!snapshot.moduleInstalled) {
            applyStatusCardTone(
                    com.google.android.material.R.attr.colorTertiaryContainer,
                    com.google.android.material.R.attr.colorOnTertiaryContainer,
                    R.drawable.ic_warning
            );
            statusTitle.setText(R.string.status_no_module_title);
            statusMessage.setText(R.string.status_no_module_msg);
        } else if (snapshot.moduleDisabled) {
            applyStatusCardTone(
                    com.google.android.material.R.attr.colorTertiaryContainer,
                    com.google.android.material.R.attr.colorOnTertiaryContainer,
                    R.drawable.ic_warning
            );
            statusTitle.setText(R.string.status_disabled_title);
            statusMessage.setText(R.string.status_disabled_msg);
        } else {
            applyStatusCardTone(
                    com.google.android.material.R.attr.colorPrimaryContainer,
                    com.google.android.material.R.attr.colorOnPrimaryContainer,
                    R.drawable.ic_check_circle
            );
            statusTitle.setText(R.string.status_active_title);
            statusMessage.setText(R.string.status_active_msg);
        }

        renderMetrics(snapshot);
        renderControls(snapshot);
        logText.setText(snapshot.lastApplyLog.isEmpty()
                ? getString(R.string.log_empty)
                : snapshot.lastApplyLog);
        updateControlsEnabled();
    }

    private void renderMetrics(MemoryDietRepository.DeviceSnapshot snapshot) {
        String unknown = getString(R.string.value_unknown);
        if (!snapshot.hasRoot) {
            metricModule.setText(unknown);
            metricMemAvail.setText(unknown);
            metricZram.setText(unknown);
            metricSlab.setText(unknown);
            metricVm.setText(unknown);
            metricCachedTrace.setText(unknown);
            return;
        }

        if (!snapshot.moduleInstalled) {
            metricModule.setText(R.string.value_not_installed);
        } else if (snapshot.moduleDisabled) {
            metricModule.setText(R.string.value_disabled);
        } else {
            String ver = snapshot.moduleVersion.isEmpty() ? "v1.0.0" : snapshot.moduleVersion;
            metricModule.setText(ver + " · " + getString(R.string.value_active_suffix));
        }

        if (snapshot.memTotalKb > 0L) {
            double availGb = snapshot.memAvailableKb / (1024.0 * 1024.0);
            double totalGb = snapshot.memTotalKb / (1024.0 * 1024.0);
            metricMemAvail.setText(String.format(Locale.US, "%.2f / %.2f GB", availGb, totalGb));
        } else {
            metricMemAvail.setText(unknown);
        }

        if (!snapshot.zramActiveAlgo.isEmpty()) {
            long memMb = snapshot.zramMemUsedBytes / (1024L * 1024L);
            double ratio = snapshot.zramRatio();
            if (ratio > 0.0) {
                metricZram.setText(String.format(Locale.US, "%s / %.2fx / %d MB",
                        snapshot.zramActiveAlgo, ratio, memMb));
            } else {
                metricZram.setText(String.format(Locale.US, "%s / %d MB",
                        snapshot.zramActiveAlgo, memMb));
            }
        } else {
            metricZram.setText(unknown);
        }

        long slabMb = snapshot.slabKb / 1024L;
        long ptMb = snapshot.pageTablesKb / 1024L;
        String thp = snapshot.liveThpMode.isEmpty() ? unknown : snapshot.liveThpMode;
        metricSlab.setText(String.format(Locale.US, "%d MB / %d MB / %s", slabMb, ptMb, thp));

        if (snapshot.liveSwappiness >= 0 && snapshot.liveVfsCachePressure >= 0 && snapshot.livePageCluster >= 0) {
            metricVm.setText(String.format(Locale.US, "%d / %d / %d",
                    snapshot.liveSwappiness, snapshot.liveVfsCachePressure, snapshot.livePageCluster));
        } else {
            metricVm.setText(unknown);
        }

        String cachedText = snapshot.liveMaxCached.isEmpty() ? unknown : snapshot.liveMaxCached;
        boolean traceRunning = "running".equalsIgnoreCase(snapshot.liveTracedState);
        String traceText = getString(traceRunning ? R.string.trace_running : R.string.trace_stopped);
        metricCachedTrace.setText(cachedText + " / " + traceText);
    }

    private void renderControls(MemoryDietRepository.DeviceSnapshot snapshot) {
        bindingUi = true;
        try {
            MemoryDietConfig cfg = snapshot.config;

            // ZRAM アルゴリズムの選択反映
            int zramId;
            switch (cfg.zramAlgo) {
                case "lz4":
                    zramId = R.id.chipZramLz4;
                    break;
                case "zstd":
                    zramId = R.id.chipZramZstd;
                    break;
                case "lzo-rle":
                    zramId = R.id.chipZramLzoRle;
                    break;
                default:
                    zramId = R.id.chipZramKeep;
                    break;
            }
            zramChipGroup.check(zramId);

            // VM / キャッシュ上限の選択反映
            selectChipIfPresent(swappinessChipGroup, swappinessToChipId(cfg.vmSwappiness));
            selectChipIfPresent(vfsChipGroup, vfsPressureToChipId(cfg.vmVfsCachePressure));
            selectChipIfPresent(cachedChipGroup, maxCachedToChipId(cfg.maxCachedProcesses));

            // 個別最適化トグルの反映
            switchThpMadvise.setChecked(cfg.thpMadvise);
            switchPageClusterZero.setChecked(cfg.vmPageClusterZero);
            switchDisableBgTracing.setChecked(cfg.disableBgTracing);
        } finally {
            bindingUi = false;
        }
    }

    private void selectChipIfPresent(ChipGroup group, int chipId) {
        if (chipId != View.NO_ID) {
            group.check(chipId);
        } else {
            group.clearCheck();
        }
    }

    private void updateControlsEnabled() {
        boolean ready = !busy
                && lastSnapshot != null
                && lastSnapshot.hasRoot
                && lastSnapshot.moduleInstalled
                && !lastSnapshot.moduleDisabled;

        Set<String> supported = lastSnapshot != null ? lastSnapshot.zramSupportedAlgos : null;
        boolean hasSupportInfo = supported != null && !supported.isEmpty();

        chipZramLz4.setEnabled(ready && (!hasSupportInfo || supported.contains("lz4")));
        chipZramZstd.setEnabled(ready && (!hasSupportInfo || supported.contains("zstd")));
        chipZramLzoRle.setEnabled(ready && (!hasSupportInfo || supported.contains("lzo-rle")));
        chipZramKeep.setEnabled(ready);

        setChipGroupEnabled(swappinessChipGroup, ready);
        setChipGroupEnabled(vfsChipGroup, ready);
        setChipGroupEnabled(cachedChipGroup, ready);

        switchThpMadvise.setEnabled(ready);
        switchPageClusterZero.setEnabled(ready);
        switchDisableBgTracing.setEnabled(ready);

        reapplyButton.setEnabled(ready);
        dropSlabButton.setEnabled(ready);
    }

    private static void setChipGroupEnabled(ChipGroup group, boolean enabled) {
        for (int i = 0; i < group.getChildCount(); i++) {
            group.getChildAt(i).setEnabled(enabled);
        }
    }

    private void applyStatusCardTone(int bgAttr, int fgAttr, int iconRes) {
        int bgColor = resolveThemeColor(bgAttr);
        int fgColor = resolveThemeColor(fgAttr);
        statusCard.setCardBackgroundColor(bgColor);
        statusIcon.setImageResource(iconRes);
        statusIcon.setImageTintList(ColorStateList.valueOf(fgColor));
        statusLabel.setTextColor(fgColor);
        statusTitle.setTextColor(fgColor);
        statusMessage.setTextColor(fgColor);
        refreshButton.setTextColor(fgColor);
    }

    private int resolveThemeColor(int attrRes) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attrRes, tv, true);
        return tv.data;
    }

    private void showSnack(String text) {
        Snackbar.make(rootView, text, Snackbar.LENGTH_SHORT)
                .setAnchorView(actionDock)
                .show();
    }

    private static int swappinessToChipId(int value) {
        switch (value) {
            case 40:
                return R.id.chipSwap40;
            case 60:
                return R.id.chipSwap60;
            case 80:
                return R.id.chipSwap80;
            case 100:
                return R.id.chipSwap100;
            default:
                return View.NO_ID;
        }
    }

    private static int chipIdToSwappiness(int id) {
        if (id == R.id.chipSwap40) {
            return 40;
        }
        if (id == R.id.chipSwap60) {
            return 60;
        }
        if (id == R.id.chipSwap80) {
            return 80;
        }
        if (id == R.id.chipSwap100) {
            return 100;
        }
        return -1;
    }

    private static int vfsPressureToChipId(int value) {
        switch (value) {
            case 100:
                return R.id.chipVfs100;
            case 130:
                return R.id.chipVfs130;
            case 150:
                return R.id.chipVfs150;
            case 180:
                return R.id.chipVfs180;
            default:
                return View.NO_ID;
        }
    }

    private static int chipIdToVfsPressure(int id) {
        if (id == R.id.chipVfs100) {
            return 100;
        }
        if (id == R.id.chipVfs130) {
            return 130;
        }
        if (id == R.id.chipVfs150) {
            return 150;
        }
        if (id == R.id.chipVfs180) {
            return 180;
        }
        return -1;
    }

    private static int maxCachedToChipId(int value) {
        switch (value) {
            case 32:
                return R.id.chipCached32;
            case 48:
                return R.id.chipCached48;
            case 64:
                return R.id.chipCached64;
            case 96:
                return R.id.chipCached96;
            case 0:
                return R.id.chipCachedStock;
            default:
                return View.NO_ID;
        }
    }

    private static int chipIdToMaxCached(int id) {
        if (id == R.id.chipCached32) {
            return 32;
        }
        if (id == R.id.chipCached48) {
            return 48;
        }
        if (id == R.id.chipCached64) {
            return 64;
        }
        if (id == R.id.chipCached96) {
            return 96;
        }
        if (id == R.id.chipCachedStock) {
            return 0;
        }
        return -1;
    }
}

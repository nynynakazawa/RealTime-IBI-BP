// ─────────────────── GreenValueAnalyzer.java ───────────────────
package com.nakazawa.realtimeibibp;

import android.content.Context;
import android.graphics.ImageFormat;
import android.media.Image;
import android.os.*;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.params.RggbChannelVector;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleOwner;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import android.hardware.camera2.CaptureResult;
import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.components.XAxis;
import com.github.mikephil.charting.components.YAxis;
import com.github.mikephil.charting.data.*;
import com.google.common.util.concurrent.ListenableFuture;
import java.io.*;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.Locale;
import android.graphics.Color;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.TotalCaptureResult;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class GreenValueAnalyzer {
    private static final String REALTIME_LOG_TAG = "RealtimeSession";
    static final int DEFAULT_FPS = 30;
    private static final double ROI_CENTER_INSET_RATIO = 0.30;
    private static final int ROI_SAMPLE_STRIDE = 4;
    private static final double GREEN_BASELINE_ALPHA = 0.02;
    private static final long QUALITY_GATE_STABLE_DURATION_MS = 10_000L;
    private static final long REST_PHASE_DURATION_MS = 120_000L;
    private static final long COLD_PHASE_DURATION_MS = 60_000L;
    private static final long RECOVERY_PHASE_DURATION_MS = 120_000L;
    private static final long MIN_PHASE_DURATION_MS = 1L;
    private static final long UI_STATE_UPDATE_INTERVAL_MS = 100L;
    private static final double QUALITY_GATE_PPG_AMPLITUDE_THRESHOLD = 1.5;
    // WHY: 暗すぎは中心ROIが指で覆えていない/露出不足を弾く。MINは現行値を維持する。
    public static final double QUALITY_GATE_MIN_Y_THRESHOLD = 35.0;
    // WHY: 明るすぎは指の腹がカメラに乗っていない状態を弾く。指ON/OFF時のY_meanをTESTで見て調整する。
    public static final double QUALITY_GATE_MAX_Y_THRESHOLD = 200.0;
    private static final float TOUCH_TARGET_TOLERANCE_DP = 40f;
    // 基準機=Pixel 8 (420dpi/160)。Pixel 8で測ったpx^2閾値を全端末で同じ物理面積として扱う。
    public static final float REFERENCE_DENSITY = 2.625f;
    // WHY: Pixel 8換算のin-zone実測で「軽く置く=基準」。これ未満は基準以下として押し込み未達にする。
    public static final double CONTACT_AREA_BASELINE = 16_000.0;
    // WHY: Pixel 8換算のin-zone実測で「一番強い=100%」。端末/被験者差はTESTで再調整する。
    public static final double CONTACT_AREA_FULL = 18_000.0;
    // WHY: 上限(=100%)。これ超は大きすぎとして弾く。100%基準と同値（TESTで調整）。
    public static final double CONTACT_AREA_MAX = 18_000.0;
    private static final int IN_ZONE_SAMPLE_COUNT = 64;
    private static final int IN_ZONE_SAMPLE_GRID_SIZE = 8;
    static final int PHASE_PLACEMENT = 0;
    private static final int PHASE_REST = 1;
    private static final int PHASE_COLD = 2;
    private static final int PHASE_RECOVERY = 3;
    /**
     * Finger-only MAP/PP research mode combines front-camera fingertip PPG
     * with the phone IMU response to continuous vibration. The response is
     * treated as VSE, never chest SCG or force-ramp oscillometry.
     */
    public static final int MODE_PASSIVE_MAP_PP = 11;

    private static final class YuvMeans {
        final double yMean;
        final double uMean;
        final double vMean;
        final double rMean;
        final double gMean;
        final double bMean;

        YuvMeans(double yMean, double uMean, double vMean,
                 double rMean, double gMean, double bMean) {
            this.yMean = yMean;
            this.uMean = uMean;
            this.vMean = vMean;
            this.rMean = rMean;
            this.gMean = gMean;
            this.bMean = bMean;
        }
    }

    private static final class TouchFrameSnapshot {
        final double contactArea;
        final double rawContactArea;
        final double inZoneContactArea;
        final double size;
        final double pressure;
        final double cx;
        final double cy;
        final double major;
        final double minor;
        final boolean valid;
        final long eventTimeMs;

        TouchFrameSnapshot(
                double contactArea,
                double rawContactArea,
                double inZoneContactArea,
                double size,
                double pressure,
                double cx,
                double cy,
                double major,
                double minor,
                boolean valid,
                long eventTimeMs) {
            this.contactArea = contactArea;
            this.rawContactArea = rawContactArea;
            this.inZoneContactArea = inZoneContactArea;
            this.size = size;
            this.pressure = pressure;
            this.cx = cx;
            this.cy = cy;
            this.major = major;
            this.minor = minor;
            this.valid = valid;
            this.eventTimeMs = eventTimeMs;
        }
    }

    public static final class OscillometricUiState {
        public final int phase;
        public final double pressTarget;
        public final double currentPressProgress;
        public final double contactArea;
        public final double rawContactArea;
        public final double inZoneContactArea;
        public final double yMean;
        public final double uMean;
        public final double vMean;
        public final double touchPressure;
        public final double touchCx;
        public final double touchCy;
        public final double touchMajor;
        public final double touchMinor;
        public final double greenValue;
        public final double dcGreenValue;
        public final boolean qualityPassed;
        public final boolean amplitudePassed;
        public final boolean exposurePassed;
        public final String exposureStatus;
        public final boolean positionPassed;
        public final boolean areaPassed;
        public final String areaStatus;
        public final boolean touchValid;
        public final long phaseRemainingMs;
        public final double imuHz;
        public final double imuVibRms;

        OscillometricUiState(
                int phase,
                double pressTarget,
                double currentPressProgress,
                double contactArea,
                double rawContactArea,
                double inZoneContactArea,
                double yMean,
                double uMean,
                double vMean,
                double touchPressure,
                double touchCx,
                double touchCy,
                double touchMajor,
                double touchMinor,
                double greenValue,
                double dcGreenValue,
                boolean qualityPassed,
                boolean amplitudePassed,
                boolean exposurePassed,
                String exposureStatus,
                boolean positionPassed,
                boolean areaPassed,
                String areaStatus,
                boolean touchValid,
                long phaseRemainingMs,
                double imuHz,
                double imuVibRms) {
            this.phase = phase;
            this.pressTarget = pressTarget;
            this.currentPressProgress = currentPressProgress;
            this.contactArea = contactArea;
            this.rawContactArea = rawContactArea;
            this.inZoneContactArea = inZoneContactArea;
            this.yMean = yMean;
            this.uMean = uMean;
            this.vMean = vMean;
            this.touchPressure = touchPressure;
            this.touchCx = touchCx;
            this.touchCy = touchCy;
            this.touchMajor = touchMajor;
            this.touchMinor = touchMinor;
            this.greenValue = greenValue;
            this.dcGreenValue = dcGreenValue;
            this.qualityPassed = qualityPassed;
            this.amplitudePassed = amplitudePassed;
            this.exposurePassed = exposurePassed;
            this.exposureStatus = exposureStatus;
            this.positionPassed = positionPassed;
            this.areaPassed = areaPassed;
            this.areaStatus = areaStatus;
            this.touchValid = touchValid;
            this.phaseRemainingMs = phaseRemainingMs;
            this.imuHz = imuHz;
            this.imuVibRms = imuVibRms;
        }
    }

    public interface OscillometricUiCallback {
        void onOscillometricUiUpdated(OscillometricUiState state);
    }

    public interface ForcedPhaseCompletionListener {
        void onForcedPhaseTimelineCompleted(String recordingId);
        default void onMeasurementLockRequested() {}
        default void onMeasurementLockReleased() {}
    }

    // ===== UI =====
    private final Context ctx;
    private final LifecycleOwner cameraLifecycle;
    private LineChart chart;
    private TextView tvValue, tvIbi, tvSd, tvHr, tvSmIbi, tvSmHr;

    // ===== グラフデータ =====
    private final List<Entry> entries = new ArrayList<>();
    private final List<Entry> idealCurveEntries = new ArrayList<>();  // 理想曲線用
    private final LineDataSet dataSet;
    private LineDataSet idealCurveDataSet;  // 理想曲線用
    private final LineData data;
    private String activeLogic = "Logic1";
    
    // 拍ごとのデータ範囲を追跡（rPPGとSIN近似を1対1で対応させるため）
    private long lastIdealEndTime = 0;  // 前回の理想曲線の終了時刻（新しい拍の検出用）
    private float lastIdealValue = Float.NaN;  // 直近の理想曲線値（NaN維持防止用）
    private final List<Float> lastIdealWaveform = new ArrayList<>();  // 直近の理想曲線波形
    private int lastIdealWaveformCursor = 0;
    private boolean idealCurveNeedsRefresh = false;  // 理想曲線のデータセットを再設定する必要があるか
    private static final double DEFAULT_SIN_PHASE_OFFSET = 0.25;
    
    // Sin波の位相オフセット（遅延補正用、-1.0～1.0の範囲、正の値で前方シフト）
    private double sinPhaseOffset = DEFAULT_SIN_PHASE_OFFSET;  // 表示用の位相を少しだけ前へ寄せる

    private RecordingData recorded;
    private long lastRecordedSinCurveEndTime = 0;

    // ===== 状態 =====
    private boolean camOpen;
    private boolean closed;
    private double  IBI;
    private volatile boolean isRecordingActive = false;
    private final ScheduledExecutorService phaseSnapshotExecutor = Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> phaseSnapshotTask;
    private volatile PhaseEventLogger phaseEvents;
    // autosave は描画系で同期実行すると波形を止めるため、
    // 頻度をさらに下げ、バックグラウンドへ逃がす。
    private static final int TRAINING_AUTOSAVE_EVERY_BEATS = 60;
    private long recordingStartTime = 0; // 記録開始時点（ミリ秒）
    private int beatCounter = 0;
    private String sessionId = "";
    private String subjectId = "";
    private int sessionNumber = 0;
    private int activeMode = -1;
    private boolean passiveMapPpMode = false;
    private long currentFrameElapsedNs = 0L;
    private long currentFrameCallbackElapsedNs = 0L;
    private String cameraTimestampSource = "unknown";
    private String appVersion = "";
    private String coefficientVersion = "";
    private String outputBaseName = "";
    private boolean greenBaselineInitialized = false;
    private double greenBaseline = 0.0;
    private final Object touchStateLock = new Object();
    private TouchFrameSnapshot latestTouchSnapshot =
            new TouchFrameSnapshot(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, 0L);
    private volatile int currentPhase = PHASE_PLACEMENT;
    private long currentPhaseStartMs = 0L;
    private final long[] phaseStartTimesMs = new long[] {-1L, -1L, -1L, -1L};
    private final long[] phaseEndTimesMs = new long[] {-1L, -1L, -1L, -1L};
    private long qualityGateStableStartMs = 0L;
    // Placement gate (2026-12): pulse amplitude over a window that holds a whole beat,
    // and a short grace so one weak frame does not restart the 10 s countdown.
    static final long QUALITY_GATE_AMPLITUDE_WINDOW_MS = 1_500L;
    static final long QUALITY_GATE_GRACE_MS = 1_000L;
    private final PulseAmplitudeWindow pulseAmplitudeWindow = new PulseAmplitudeWindow(QUALITY_GATE_AMPLITUDE_WINDOW_MS);
    private long lastQualityPassedMs = 0L;
    private boolean forcedPhaseTimelineEnabled = false;
    private boolean forcedPhaseAutoStop = true;
    private long forcedPlacementDurationMs = QUALITY_GATE_STABLE_DURATION_MS;
    private long forcedRestDurationMs = REST_PHASE_DURATION_MS;
    private long forcedColdDurationMs = COLD_PHASE_DURATION_MS;
    private long forcedRecoveryDurationMs = RECOVERY_PHASE_DURATION_MS;
    // Protocol lengths the PC asks for (2026-12). Unlike the forced test timeline they
    // change only how long rest / task / recovery last; placement keeps its quality gate.
    static final long MAX_PROTOCOL_PHASE_MS = 3_600_000L;
    private long protocolPlacementDurationMs = QUALITY_GATE_STABLE_DURATION_MS;
    private long protocolRestDurationMs = REST_PHASE_DURATION_MS;
    private long protocolColdDurationMs = COLD_PHASE_DURATION_MS;
    private long protocolRecoveryDurationMs = RECOVERY_PHASE_DURATION_MS;
    private boolean forcedPhaseCompletionNotified = false;
    private boolean measurementLockRequested = false;
    private boolean lastQualityGatePassed = false;
    private boolean lastAmplitudeGatePassed = false;
    private boolean lastExposureGatePassed = false;
    private boolean lastPositionGatePassed = false;
    private boolean lastAreaGatePassed = false;
    private double phase2BaselineArea = 0.0;
    private double phase2TargetArea = 0.0;
    private int lastBeatFrameIndex = 0;
    private long lastUiStateDispatchMs = 0L;
    private int screenWidthPx = 0;
    private int screenHeightPx = 0;
    private float overlayWidthPx = 0f;
    private float overlayHeightPx = 0f;
    private float touchTargetCenterX = 0f;
    private float touchTargetCenterY = 0f;
    private float touchTargetHalfWidthPx = 0f;
    private float touchTargetHalfHeightPx = 0f;
    private float touchTargetTopYPx = 0f;
    private float cameraHoleCenterX = 0f;
    private float cameraHoleCenterY = 0f;
    private float cameraToTouchOffsetPx = 0f;
    private float touchTargetTolerancePx = 0f;
    private float deviceDensity = REFERENCE_DENSITY;
    private boolean testModeActive = false; // TEMP: テスト用 後で削除

    // ISO管理
    private int currentISO = 600; // デフォルト値
    private boolean isDetectionEnabled = true; // 検出有効フラグ
    
    // 直前の有効な値を保持（ISO < 300の時に使用）
    private double lastValidBpm = 0.0;
    private double lastValidSd = 0.0;

    // カメラ設定情報
    private float currentFNumber = 0.0f;
    private long currentExposureTime = 0;
    private int currentWhiteBalanceMode = 0;
    private float currentFocusDistance = 0.0f;
    private float currentColorTemperature = 0.0f;
    private float currentAperture = 0.0f;
    private float currentSensorSensitivity = 0.0f;
    private double currentFps = DEFAULT_FPS;
    private long lastCaptureResultTimestampMs = 0L;
    
    // カメラ関連
    private ProcessCameraProvider cameraProvider;
    private CameraSelector cameraSelector;
    private ImageAnalysis activeImageAnalysis;
    private ExecutorService cameraProcessingExecutor;

    // ===== ロジック =====
    private final Map<String, LogicProcessor> logicMap = new HashMap<>();

    // ===== ハンドラ =====
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService persistenceExecutor = Executors.newSingleThreadExecutor();
    private volatile boolean trainingAutosaveInFlight = false;
    private final VibrationBurstController vibrationBurstController;
    private final ImuRecorder imuRecorder;

    // 外部から注入されるBP推定器
    private RealtimeBP bpEstimator;
    private SinBPDistortion sinBPDistortion;  // SinBP(D)推定器
    private SinBPModel sinBPModel;  // SinBP(M)推定器

    // MainActivity側の同じReatimeBPをセット
    public void setBpEstimator(RealtimeBP estimator) {
        this.bpEstimator = estimator;
        // Logic1とLogic2への参照を設定
        if (estimator != null && !passiveMapPpMode) {
            Logic1 l1 = (Logic1) logicMap.computeIfAbsent("Logic1", k -> new Logic1());
            Logic2 l2 = (Logic2) logicMap.computeIfAbsent("Logic2", k -> new Logic2());
            l1.setBPFrameCallback(estimator::update);
            l2.setBPFrameCallback(estimator::update);
            estimator.setLogicRef(l1);  // デフォルトでLogic1を設定
        }
    }
    
    // SinBP(D)をセット
    public void setSinBPDistortion(SinBPDistortion estimator) {
        this.sinBPDistortion = estimator;
        // Logic1とLogic2への参照を設定
        if (estimator != null) {
            Logic1 l1 = (Logic1) logicMap.computeIfAbsent("Logic1", k -> new Logic1());
            Logic2 l2 = (Logic2) logicMap.computeIfAbsent("Logic2", k -> new Logic2());
            l1.setSinBPCallback(estimator::update);
            l2.setSinBPCallback(estimator::update);
            estimator.setLogicRef(l1);  // デフォルトでLogic1を設定
        }
    }
    
    // SinBP(M)をセット
    public void setSinBPModel(SinBPModel estimator) {
        this.sinBPModel = estimator;
        // Logic1とLogic2への参照を設定
        if (estimator != null) {
            Logic1 l1 = (Logic1) logicMap.computeIfAbsent("Logic1", k -> new Logic1());
            Logic2 l2 = (Logic2) logicMap.computeIfAbsent("Logic2", k -> new Logic2());
            l1.setSinBPModelCallback(estimator::update);
            l2.setSinBPModelCallback(estimator::update);
            estimator.setLogicRef(l1);  // デフォルトでLogic1を設定
        }
    }
    
    // Camera X API 色温度関連情報のコールバック
    public interface CameraInfoCallback {
        void onCameraInfoUpdated(float fNumber, int iso, long exposureTime, 
                                float colorTemperature, int whiteBalanceMode, 
                                float focusDistance, float aperture, float sensorSensitivity,
                                String awbGainText, double fps);
    }
    private volatile CameraInfoCallback cameraInfoCallback;
    private volatile OscillometricUiCallback oscillometricUiCallback;
    private ForcedPhaseCompletionListener forcedPhaseCompletionListener;
    public void setCameraInfoCallback(CameraInfoCallback callback) {
        this.cameraInfoCallback = callback;
    }

    private String formatAwbGainText(RggbChannelVector gains) {
        if (gains == null) {
            return "N/A";
        }
        // WHY: 色温度への推定変換は端末依存で重いため、CaptureResultのAWB R/Bゲインをそのまま表示する。
        return String.format(Locale.getDefault(), "R %.2f / B %.2f",
                gains.getRed(), gains.getBlue());
    }

    public void setOscillometricUiCallback(OscillometricUiCallback callback) {
        this.oscillometricUiCallback = callback;
    }

    public void setForcedPhaseCompletionListener(ForcedPhaseCompletionListener listener) {
        this.forcedPhaseCompletionListener = listener;
    }

    public void configureForcedPhaseTimeline(
            boolean enabled,
            boolean autoStop,
            long placementDurationMs,
            long restDurationMs,
            long coldDurationMs,
            long recoveryDurationMs) {
        forcedPhaseTimelineEnabled = enabled;
        forcedPhaseAutoStop = autoStop;
        forcedPlacementDurationMs = sanitizePhaseDuration(
                placementDurationMs,
                QUALITY_GATE_STABLE_DURATION_MS);
        forcedRestDurationMs = sanitizePhaseDuration(restDurationMs, REST_PHASE_DURATION_MS);
        forcedColdDurationMs = sanitizePhaseDuration(coldDurationMs, COLD_PHASE_DURATION_MS);
        forcedRecoveryDurationMs = sanitizePhaseDuration(recoveryDurationMs, RECOVERY_PHASE_DURATION_MS);
        forcedPhaseCompletionNotified = false;
        Log.i(REALTIME_LOG_TAG, String.format(Locale.US,
                "forcedPhaseTimeline enabled=%s autoStop=%s placement=%d rest=%d cold=%d recovery=%d",
                forcedPhaseTimelineEnabled,
                forcedPhaseAutoStop,
                forcedPlacementDurationMs,
                forcedRestDurationMs,
                forcedColdDurationMs,
                forcedRecoveryDurationMs));
    }

    private long sanitizePhaseDuration(long requestedDurationMs, long defaultDurationMs) {
        if (requestedDurationMs <= 0L) {
            return defaultDurationMs;
        }
        return Math.max(MIN_PHASE_DURATION_MS, requestedDurationMs);
    }

    /** How long placement quality must hold before rest starts; 0 or less keeps 10 s. */
    public synchronized void configurePlacementDuration(long placementMs) {
        protocolPlacementDurationMs = protocolDuration(placementMs, QUALITY_GATE_STABLE_DURATION_MS);
        Log.i(REALTIME_LOG_TAG, "protocol placement=" + protocolPlacementDurationMs);
    }

    /** Rest / task / recovery lengths for the next recording; 0 or less keeps the built-in length. */
    public synchronized void configureProtocolDurations(long restMs, long coldMs, long recoveryMs) {
        protocolRestDurationMs = protocolDuration(restMs, REST_PHASE_DURATION_MS);
        protocolColdDurationMs = protocolDuration(coldMs, COLD_PHASE_DURATION_MS);
        protocolRecoveryDurationMs = protocolDuration(recoveryMs, RECOVERY_PHASE_DURATION_MS);
        Log.i(REALTIME_LOG_TAG, String.format(Locale.US, "protocol durations rest=%d task=%d recovery=%d",
                protocolRestDurationMs, protocolColdDurationMs, protocolRecoveryDurationMs));
    }

    static long protocolDuration(long requestedMs, long defaultMs) {
        if (requestedMs <= 0L) {
            return defaultMs;
        }
        return Math.min(MAX_PROTOCOL_PHASE_MS, Math.max(MIN_PHASE_DURATION_MS, requestedMs));
    }

    private long getActivePlacementDurationMs() {
        return forcedPhaseTimelineEnabled ? forcedPlacementDurationMs : protocolPlacementDurationMs;
    }

    private long getActiveRestDurationMs() {
        return forcedPhaseTimelineEnabled ? forcedRestDurationMs : protocolRestDurationMs;
    }

    private long getActiveColdDurationMs() {
        return forcedPhaseTimelineEnabled ? forcedColdDurationMs : protocolColdDurationMs;
    }

    private long getActiveRecoveryDurationMs() {
        return forcedPhaseTimelineEnabled ? forcedRecoveryDurationMs : protocolRecoveryDurationMs;
    }

    public synchronized void setTestModeActive(boolean active) { // TEMP: テスト用 後で削除
        testModeActive = active; // TEMP: テスト用 後で削除
        if (testModeActive && !isRecordingActive) { // TEMP: テスト用 後で削除
            resetOscillometricState(); // TEMP: テスト用 後で削除
            // WHY: TESTでもPHASE_COLDで連続振動を鳴らすため、同時にIMUを回して振動量をライブ表示する。
            imuRecorder.start(); // TEMP: テスト用 後で削除
            setCurrentPhase(PHASE_PLACEMENT, System.currentTimeMillis()); // TEMP: テスト用 後で削除
        } else if (!testModeActive && !isRecordingActive) { // TEMP: テスト用 後で削除
            // WHY: TESTがPHASE_COLDまで進むと連続振動が起動する。録画なしでTESTを切ると
            //      phaseを進めるフレームが来ず、明示停止しないとバイブが鳴り続けるため、ここで確実に止める。
            setCurrentPhase(PHASE_PLACEMENT, System.currentTimeMillis()); // TEMP: テスト用 後で削除
            vibrationBurstController.stop(); // TEMP: テスト用 後で削除
            imuRecorder.stop(); // TEMP: テスト用 後で削除
        } // TEMP: テスト用 後で削除
    } // TEMP: テスト用 後で削除

    public void updateTouchMeasurements(
            float cx,
            float cy,
            float major,
            float minor,
            float size,
            float pressure,
            boolean valid,
            long eventTimeMs) {
        updateTouchMeasurements(
                new float[] {cx},
                new float[] {cy},
                new float[] {major},
                new float[] {minor},
                new float[] {size},
                new float[] {pressure},
                1,
                valid,
                eventTimeMs);
    }

    public void updateTouchMeasurements(
            float[] cxs,
            float[] cys,
            float[] majors,
            float[] minors,
            float[] sizes,
            float[] pressures,
            int pointerCount,
            boolean valid,
            long eventTimeMs) {
        int safePointerCount = Math.max(0, Math.min(pointerCount,
                Math.min(Math.min(cxs != null ? cxs.length : 0, cys != null ? cys.length : 0),
                        Math.min(Math.min(majors != null ? majors.length : 0, minors != null ? minors.length : 0),
                                Math.min(sizes != null ? sizes.length : 0, pressures != null ? pressures.length : 0)))));
        double rawContactArea = 0.0;
        double inZoneContactArea = 0.0;
        double representativeSize = 0.0;
        double representativePressure = 0.0;
        double representativeCx = 0.0;
        double representativeCy = 0.0;
        double representativeMajor = 0.0;
        double representativeMinor = 0.0;
        double largestPointerArea = -1.0;

        for (int i = 0; i < safePointerCount; i++) {
            double safeMajor = Math.max(0.0, majors[i]);
            double safeMinor = Math.max(0.0, minors[i]);
            double normalizedSize = Math.max(0.0, sizes[i]);
            double pointerArea = (Math.PI * safeMajor * safeMinor) / 4.0;
            if (pointerArea <= 0.0 && normalizedSize > 0.0 && overlayWidthPx > 0f && overlayHeightPx > 0f) {
                // 一部端末では major/minor が不安定なので、標準 API の getSize を面積代理の保険に使う。
                pointerArea = normalizedSize * overlayWidthPx * overlayHeightPx;
                double fallbackDiameter = 2.0 * Math.sqrt(pointerArea / Math.PI);
                safeMajor = fallbackDiameter;
                safeMinor = fallbackDiameter;
            }
            rawContactArea += pointerArea;
            inZoneContactArea += computeInZoneContactArea(cxs[i], cys[i], safeMajor, safeMinor, pointerArea);
            if (pointerArea > largestPointerArea) {
                largestPointerArea = pointerArea;
                representativeSize = normalizedSize;
                representativePressure = Math.max(0.0, pressures[i]);
                representativeCx = cxs[i];
                representativeCy = cys[i];
                representativeMajor = safeMajor;
                representativeMinor = safeMinor;
            }
        }

        double normalizedInZoneContactArea = normalizeContactAreaToReferenceDensity(inZoneContactArea);
        double contactArea = valid ? normalizedInZoneContactArea : 0.0;
        if (!valid || safePointerCount <= 0) {
            rawContactArea = 0.0;
            normalizedInZoneContactArea = 0.0;
            contactArea = 0.0;
        }
        synchronized (touchStateLock) {
            latestTouchSnapshot = new TouchFrameSnapshot(
                    contactArea,
                    rawContactArea,
                    normalizedInZoneContactArea,
                    representativeSize,
                    representativePressure,
                    representativeCx,
                    representativeCy,
                    representativeMajor,
                    representativeMinor,
                    valid,
                    eventTimeMs);
        }
    }

    private double normalizeContactAreaToReferenceDensity(double areaPx2) {
        if (areaPx2 <= 0.0) {
            return 0.0;
        }
        float safeDensity = deviceDensity > 0f ? deviceDensity : REFERENCE_DENSITY;
        double densityScale = REFERENCE_DENSITY / safeDensity;
        // WHY: 面積は長さの2乗なので、端末px^2をPixel 8基準px^2へ密度比の2乗で換算する。
        return areaPx2 * densityScale * densityScale;
    }

    private double computeInZoneContactArea(double cx, double cy, double major, double minor, double rawArea) {
        if (rawArea <= 0.0 || major <= 0.0 || minor <= 0.0) {
            return 0.0;
        }
        if (touchTargetHalfWidthPx <= 0f || touchTargetHalfHeightPx <= 0f) {
            return rawArea;
        }

        double radiusX = major / 2.0;
        double radiusY = minor / 2.0;
        int insideCount = 0;
        // WHY: 解析フレームごとの軽量処理に収めるため、接触楕円とゾーン楕円の重なりは固定64点の面積比で近似する。
        for (int i = 0; i < IN_ZONE_SAMPLE_COUNT; i++) {
            int gridX = i % IN_ZONE_SAMPLE_GRID_SIZE;
            int gridY = i / IN_ZONE_SAMPLE_GRID_SIZE;
            double u = (gridX + 0.5) / IN_ZONE_SAMPLE_GRID_SIZE;
            double v = (gridY + 0.5) / IN_ZONE_SAMPLE_GRID_SIZE;
            double radius = Math.sqrt(u);
            double theta = 2.0 * Math.PI * v;
            double sampleX = cx + radiusX * radius * Math.cos(theta);
            double sampleY = cy + radiusY * radius * Math.sin(theta);
            if (isInsideTouchTargetHalfEllipse(sampleX, sampleY)) {
                insideCount++;
            }
        }
        return rawArea * (insideCount / (double) IN_ZONE_SAMPLE_COUNT);
    }

    private boolean isInsideTouchTargetHalfEllipse(double x, double y) {
        if (touchTargetHalfWidthPx <= 0f || touchTargetHalfHeightPx <= 0f) {
            return true;
        }
        if (y < touchTargetTopYPx) {
            return false;
        }
        double dx = (x - touchTargetCenterX) / touchTargetHalfWidthPx;
        double dy = (y - touchTargetTopYPx) / touchTargetHalfHeightPx;
        return dx * dx + dy * dy <= 1.0;
    }

    public synchronized void setTouchTargetGeometry(
            int screenWidthPx,
            int screenHeightPx,
            float overlayWidthPx,
            float overlayHeightPx,
            float cameraHoleCenterX,
            float cameraHoleCenterY,
            float touchTargetCenterX,
            float touchTargetTopY,
            float touchTargetHalfWidthPx,
            float touchTargetFullHeightPx,
            float cameraToTouchOffsetPx) {
        this.screenWidthPx = screenWidthPx;
        this.screenHeightPx = screenHeightPx;
        this.overlayWidthPx = overlayWidthPx;
        this.overlayHeightPx = overlayHeightPx;
        this.cameraHoleCenterX = cameraHoleCenterX;
        this.cameraHoleCenterY = cameraHoleCenterY;
        this.touchTargetCenterX = touchTargetCenterX;
        this.touchTargetTopYPx = touchTargetTopY;
        this.touchTargetCenterY = touchTargetTopY + touchTargetFullHeightPx / 2f;
        this.touchTargetHalfWidthPx = touchTargetHalfWidthPx;
        this.touchTargetHalfHeightPx = touchTargetFullHeightPx;
        this.cameraToTouchOffsetPx = cameraToTouchOffsetPx;
        this.touchTargetTolerancePx = dpToPx(TOUCH_TARGET_TOLERANCE_DP);
    }

    public void configureSession(
            String sessionId,
            String subjectId,
            int sessionNumber,
            int mode,
            String appVersion,
            String coefficientVersion,
            String outputBaseName) {
        this.sessionId = sessionId != null ? sessionId : "";
        this.subjectId = subjectId != null ? subjectId : "";
        this.sessionNumber = sessionNumber;
        this.activeMode = mode;
        this.appVersion = appVersion != null ? appVersion : "";
        this.coefficientVersion = coefficientVersion != null ? coefficientVersion : "";
        this.outputBaseName = outputBaseName != null ? outputBaseName : "";
    }

    public void setPassiveMapPpMode(boolean enabled) {
        if (passiveMapPpMode != enabled) {
            passiveMapPpMode = enabled;
            setLegacyEstimatorsEnabled(!enabled);
        }
        // Mode 11 uses the raw fingertip PPG and vibration-response features
        // offline. Keep the legacy sinusoidal guide data in memory for the
        // other modes, but do not render it during passive MAP/PP capture.
        if (idealCurveDataSet != null) {
            idealCurveDataSet.setVisible(!enabled);
            if (chart != null) {
                chart.invalidate();
            }
        }
        // The camera selector is fixed to the front camera for this app. Do not
        // rebind here: the analyzer is already active and rebinding without a
        // provider unbind would duplicate processImage callbacks.
    }

    /**
     * Mode 11 is evaluated by the offline fingertip-PPG pipeline.  Disconnect
     * the legacy per-beat BP callbacks so their coefficients cannot be shown
     * as if they were validated mode-11 MAP/PP predictions.
     */
    private void setLegacyEstimatorsEnabled(boolean enabled) {
        Logic1 l1 = (Logic1) logicMap.computeIfAbsent("Logic1", k -> new Logic1());
        Logic2 l2 = (Logic2) logicMap.computeIfAbsent("Logic2", k -> new Logic2());
        if (!enabled) {
            l1.setBPFrameCallback(null);
            l2.setBPFrameCallback(null);
            l1.setSinBPCallback(null);
            l2.setSinBPCallback(null);
            l1.setSinBPModelCallback(null);
            l2.setSinBPModelCallback(null);
            return;
        }
        if (bpEstimator != null) {
            l1.setBPFrameCallback(bpEstimator::update);
            l2.setBPFrameCallback(bpEstimator::update);
            bpEstimator.setLogicRef(l1);
        }
        if (sinBPDistortion != null) {
            l1.setSinBPCallback(sinBPDistortion::update);
            l2.setSinBPCallback(sinBPDistortion::update);
        }
        if (sinBPModel != null) {
            l1.setSinBPModelCallback(sinBPModel::update);
            l2.setSinBPModelCallback(sinBPModel::update);
        }
    }

    public synchronized void setDeviceDensity(float density) {
        // WHY: 未取得/異常値なら基準密度に戻し、Pixel 8では係数1で従来px^2と一致させる。
        deviceDensity = density > 0f ? density : REFERENCE_DENSITY;
    }

    // ===== コンストラクタ =====
    GreenValueAnalyzer(Context context, LifecycleOwner cameraLifecycle) {
        ctx = context.getApplicationContext();
        this.cameraLifecycle = cameraLifecycle;
        vibrationBurstController = new VibrationBurstController(ctx);
        imuRecorder = new ImuRecorder(ctx, vibrationBurstController, this::getCurrentPhaseForImu);
        recorded = newRecordingData();

        // 実測波形データセット
        dataSet = new LineDataSet(entries, "実測波形");
        dataSet.setLineWidth(2);
        dataSet.setColor(Color.parseColor("#78CCCC"));
        dataSet.setDrawValues(false);  // 値ラベルを非表示
        dataSet.setDrawCircles(false);  // 点を非表示
        
        // 理想曲線データセット
        idealCurveDataSet = new LineDataSet(idealCurveEntries, "理想曲線(非対称sin)");
        idealCurveDataSet.setLineWidth(2);
        idealCurveDataSet.setColor(Color.parseColor("#FF6B6B"));  // 赤色
        idealCurveDataSet.setDrawValues(false);
        idealCurveDataSet.setDrawCircles(false);
        idealCurveDataSet.setMode(LineDataSet.Mode.LINEAR);  // 線形補間モード
        idealCurveDataSet.setDrawFilled(false);  // 塗りつぶしを無効化
        // 実線表示（破線を無効化）

        data = new LineData(dataSet, idealCurveDataSet);
    }

    void attachViews(LineChart chart, TextView tvValue, TextView tvIbi, TextView tvSd,
                     TextView tvHr, TextView tvSmIbi, TextView tvSmHr) {
        this.chart = chart;
        this.tvValue = tvValue;
        this.tvIbi = tvIbi;
        this.tvSd = tvSd;
        this.tvHr = tvHr;
        this.tvSmIbi = tvSmIbi;
        this.tvSmHr = tvSmHr;
        chart.getLegend().setEnabled(true);
        chart.setData(data);
        chart.getDescription().setEnabled(false);
        chart.getLegend().setTextColor(Color.WHITE);  // 凡例の文字色を白に

        XAxis x = chart.getXAxis();
        x.setPosition(XAxis.XAxisPosition.BOTTOM);
        x.setDrawGridLines(false);
        x.setTextSize(14f);  // X軸の目盛数字サイズを 14dp 相当に

        YAxis y = chart.getAxisLeft();
        y.setAxisMinimum(0);
        y.setAxisMaximum(255);
        y.setDrawGridLines(false);
        y.setTextSize(14f);  // Y軸の目盛数字サイズを 14dp 相当に

        chart.getAxisRight().setEnabled(false);

    }

    void detachViews() {
        chart = null;
        tvValue = tvIbi = tvSd = tvHr = tvSmIbi = tvSmHr = null;
        setCameraInfoCallback(null);
        setOscillometricUiCallback(null);
    }

    // ===== ロジック選択 =====
    public synchronized void setActiveLogic(String n) {
        if (isRecordingActive) {
            return;
        }
        this.activeLogic = n;
        LogicProcessor logicProcessor = logicMap.computeIfAbsent(n, k -> {
            switch (k) {
                default:       return new Logic1();
                case "Logic2": return new Logic2();
            }
        });
        
        // アクティブなロジックに応じてRealtimeBPとSinBPDistortionの参照を更新
        if (!passiveMapPpMode && logicProcessor instanceof BaseLogic) {
            BaseLogic logic = (BaseLogic) logicProcessor;
            if (bpEstimator != null) {
                bpEstimator.setLogicRef(logic);
            }
            if (sinBPDistortion != null) {
                sinBPDistortion.setLogicRef(logic);
            }
            if (sinBPModel != null) {
                sinBPModel.setLogicRef(logic);
            }
        }
    }

    synchronized String getActiveLogic() {
        return activeLogic;
    }

    public double getLatestIbi() { return IBI; }
    
    public double getCurrentIBI() { return IBI; }
    
    /**
     * Sin波の位相オフセットを設定（遅延補正用）
     * @param offset 位相オフセット（0.0～1.0の範囲、正の値で前方シフト、負の値で後方シフト）
     *                例: 0.1 = 周期の10%前方シフト（遅延を補正）
     */
    public void setSinPhaseOffset(double offset) {
        // -1.0～1.0の範囲に制限
        this.sinPhaseOffset = Math.max(-1.0, Math.min(1.0, offset));
        Log.d("GreenValueAnalyzer", String.format(Locale.getDefault(),
                "Sin phase offset set to: %.4f (%.2f%% of cycle)", 
                sinPhaseOffset, sinPhaseOffset * 100.0));
    }
    
    /**
     * Sin波の位相オフセットを取得
     */
    public double getSinPhaseOffset() {
        return sinPhaseOffset;
    }

    // ===== カメラ起動 =====
    public void startCamera() {
        if (closed || camOpen) return;
        // Keep Mode 11's legacy BP callbacks disabled even if the camera is
        // started after the mode has already been selected.
        setLegacyEstimatorsEnabled(!passiveMapPpMode);

        camOpen = true;
        ListenableFuture<ProcessCameraProvider> f =
                ProcessCameraProvider.getInstance(ctx);

        f.addListener(() -> {
            if (closed) return;
            try {
                ProcessCameraProvider p = f.get();
                bindImageAnalysis(p);   // bindAnalysis → bindImageAnalysis
                camOpen = true;
            } catch (Exception e) {
                camOpen = false;
                Log.e("GreenValueAnalyzer", "Camera bind failed", e);
            }
        }, ContextCompat.getMainExecutor(ctx));  // ‘context’ → ‘ctx’
    }


    // Camera2Interop の Experimental API を利用するので OptIn を付与
    @OptIn(markerClass = androidx.camera.camera2.interop.ExperimentalCamera2Interop.class)
    private void bindImageAnalysis(@NonNull ProcessCameraProvider cameraProvider) {
        this.cameraProvider = cameraProvider;
        ImageAnalysis.Builder builder = new ImageAnalysis.Builder()
                .setTargetResolution(new Size(240, 180))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST);

        // Camera2InteropでCaptureCallbackを追加
        Camera2Interop.Extender<ImageAnalysis> ext = new Camera2Interop.Extender<>(builder);
        ext.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                new Range<>(30, 30));
        ext.setSessionCaptureCallback(new CameraCaptureSession.CaptureCallback() {
            @Override
            public void onCaptureCompleted(@NonNull CameraCaptureSession session,
                                           @NonNull CaptureRequest request,
                                           @NonNull TotalCaptureResult result) {
                // 動的な値を取得
                Float aperture = result.get(CaptureResult.LENS_APERTURE);
                Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
                Long exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                Integer wbMode = result.get(CaptureResult.CONTROL_AWB_MODE);
                Float focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE);
                RggbChannelVector colorGains = result.get(CaptureResult.COLOR_CORRECTION_GAINS);

                // nullチェックとデフォルト値
                float fNumberValue = (aperture != null) ? aperture : -1.0f;
                int isoValue = (iso != null) ? iso : -1;
                long exposureTimeValue = (exposure != null) ? exposure : -1L;
                int wbModeValue = (wbMode != null) ? wbMode : -1;
                float focusValue = (focus != null) ? focus : -1.0f;
                String awbGainText = formatAwbGainText(colorGains);
                long nowMs = System.currentTimeMillis();
                if (lastCaptureResultTimestampMs > 0L && nowMs > lastCaptureResultTimestampMs) {
                    currentFps = 1000.0 / (nowMs - lastCaptureResultTimestampMs);
                }
                lastCaptureResultTimestampMs = nowMs;
                if (fNumberValue >= 0f) {
                    currentFNumber = fNumberValue;
                    currentAperture = fNumberValue;
                }
                if (isoValue >= 0) {
                    currentISO = isoValue;
                    currentSensorSensitivity = isoValue;
                }
                if (exposureTimeValue >= 0L) {
                    currentExposureTime = exposureTimeValue;
                }
                if (wbModeValue >= 0) {
                    currentWhiteBalanceMode = wbModeValue;
                }
                if (focusValue >= 0f) {
                    currentFocusDistance = focusValue;
                }
                currentColorTemperature = 0.0f;

                                 // コールバックでUIに反映
                 CameraInfoCallback callback = cameraInfoCallback;
                 if (callback != null) {
                     callback.onCameraInfoUpdated(
                             fNumberValue, isoValue, exposureTimeValue, 0.0f, // 色温度は直接APIが無いため表示側ではAWB gainを使う。
                             wbModeValue, focusValue, fNumberValue, isoValue,
                             awbGainText, currentFps
                     );
                 }
                 
                if (isoValue >= 0) {
                    // The processing controls must keep receiving ISO even between Activities.
                    ui.post(() -> applyCameraIso(isoValue));
                    if (bpEstimator != null) {
                        bpEstimator.updateISO(isoValue);
                    }
                }
            }
        });

        ImageAnalysis imageAnalysis = builder.build();
        ExecutorService processingExecutor = Executors.newSingleThreadExecutor();
        activeImageAnalysis = imageAnalysis;
        cameraProcessingExecutor = processingExecutor;

        CameraSelector cameraSelector = new CameraSelector.Builder()
                // Mode 11 is intentionally back on the front camera. The only
                // physiological raw signal available in this protocol is fingertip PPG.
                .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                .build();
        this.cameraSelector = cameraSelector;

        imageAnalysis.setAnalyzer(processingExecutor, this::processImage);

        Camera boundCamera = cameraProvider.bindToLifecycle(
                cameraLifecycle,
                cameraSelector,
                imageAnalysis);
        Integer timestampSource = Camera2CameraInfo.from(boundCamera.getCameraInfo())
                .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
        if (timestampSource == null) {
            cameraTimestampSource = "unavailable";
        } else if (timestampSource == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME) {
            cameraTimestampSource = "realtime";
        } else if (timestampSource == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN) {
            cameraTimestampSource = "unknown";
        } else {
            cameraTimestampSource = "other_" + timestampSource;
        }
        // Front-camera mode uses the existing screen illumination. The protocol
        // has no torch/rear-camera signal path.
        boundCamera.getCameraControl().enableTorch(false);
    }
    
    // ===== フレーム解析 =====
    @OptIn(markerClass = ExperimentalGetImage.class)
    private void processImage(ImageProxy proxy) {
        try {
            // Stop takes the same monitor as the entire frame, including beat and waveform appends.
            synchronized (this) {
                processFrame(proxy);
            }
        } finally {
            proxy.close();
        }
    }

    @OptIn(markerClass = ExperimentalGetImage.class)
    private void processFrame(ImageProxy proxy) {
        Image img = proxy.getImage();
        if (img != null &&
                img.getFormat() == ImageFormat.YUV_420_888) {

            currentFrameCallbackElapsedNs = SystemClock.elapsedRealtimeNanos();
            PhaseEventLogger recording = phaseEvents;
            if (recording != null) {
                recording.frameArrived(currentFrameCallbackElapsedNs / 1_000_000L);
            }
            long sensorTimestampNs = proxy.getImageInfo().getTimestamp();
            currentFrameElapsedNs = sensorTimestampNs > 0L
                    ? sensorTimestampNs
                    : currentFrameCallbackElapsedNs;

            YuvMeans yuvMeans = getRoiYuvMeans(img);
            // YUV_420_888 plane 1 is Cb (blue-difference chroma), not RGB green.
            // Use the correctly reconstructed G channel for fingertip PPG.
            double g = yuvMeans.gMean;
            long frameTimestampMs = System.currentTimeMillis();
            LogicProcessor lp = logicMap.get(activeLogic);

            if (lp != null) {
                if (lp instanceof BaseLogic) {
                    ((BaseLogic) lp).setCurrentFrameTimestampMs(frameTimestampMs);
                }
                LogicResult r = lp.processGreenValueData(g);
                TouchFrameSnapshot touchSnapshot = getLatestTouchSnapshot();
                OscillometricUiState oscillometricUiState = null;
                double frameGreenForRecording = r != null ? r.getCorrectedGreenValue() : g;
                if (isRecordingActive) {
                    oscillometricUiState = updateOscillometricStateAndRecordFrame(
                            frameTimestampMs,
                            frameGreenForRecording,
                            g,
                            yuvMeans,
                            touchSnapshot);
                } else if (testModeActive) { // TEMP: テスト用 後で削除
                    oscillometricUiState = buildOscillometricUiState( // TEMP: テスト用 後で削除
                            frameTimestampMs, // TEMP: テスト用 後で削除
                            frameGreenForRecording, // TEMP: テスト用 後で削除
                            updateGreenBaseline(frameGreenForRecording), // TEMP: テスト用 後で削除
                            yuvMeans, // TEMP: テスト用 後で削除
                            touchSnapshot, // TEMP: テスト用 後で削除
                            true); // TEMP: テスト用 後で削除
                } else {
                    oscillometricUiState = buildOscillometricUiState(
                            frameTimestampMs,
                            frameGreenForRecording,
                            updateGreenBaseline(frameGreenForRecording),
                            yuvMeans,
                            touchSnapshot,
                            false);
                }
                
                // ISOが300未満の場合でもUI更新とチャート表示は行う
                if (r != null) {
                    lp.calculateSmoothedValueRealTime(r.getIbi(), r.getBpmSd());

                    // 有効な値を保存（ISO < 300の時に使用）
                    if (r.getHeartRate() > 0) {
                        lastValidBpm = r.getHeartRate();
                    }
                    if (r.getBpmSd() > 0) {
                        lastValidSd = r.getBpmSd();
                    }

                    // ★ isRecordingActive フラグが true の場合のみデータを記録
                    if (isRecordingActive && isDetectionValid()) {
                        recorded.recIbi.add(r.getIbi());
                        recorded.recSd.add(r.getBpmSd());
                        long currentTimestamp = frameTimestampMs;
                        recorded.recIbiTs.add(currentTimestamp);
                        
                        // 学習用データの記録（IBIが更新されたタイミングで記録）
                        // IBIが前回と異なる場合（新しい拍が検出された場合）のみ記録
                        boolean isNewBeat = recorded.recIbi.size() == 1 ||
                            (recorded.recIbi.size() > 1 && Double.compare(recorded.recIbi.get(recorded.recIbi.size() - 1), recorded.recIbi.get(recorded.recIbi.size() - 2)) != 0);
                        
                        if (isNewBeat) {
                            recorded.recTrainingTs.add(currentTimestamp);
                            beatCounter += 1;
                            recorded.recBeatIndex.add(beatCounter);
                            recorded.recModeIndex.add(activeMode);
                            recorded.recIso.add(currentISO);
                            recorded.recExposureTime.add(currentExposureTime);
                            recorded.recWhiteBalanceMode.add(currentWhiteBalanceMode);
                            recorded.recFocusDistance.add((double) currentFocusDistance);
                            recorded.recFNumber.add((double) currentFNumber);
                            recorded.recAperture.add((double) currentAperture);
                            recorded.recSensorSensitivity.add((double) currentSensorSensitivity);
                            recorded.recColorTemperature.add((double) currentColorTemperature);
                            recorded.recFps.add((int) Math.round(currentFps));
                            recorded.recIsValidBeat.add(isDetectionValid() ? 1 : 0);
                            recorded.recArtifactFlag.add(0);
                            appendBeatContextMetrics();
                            
                            // Method1 (RealtimeBP) 特徴量
                            if (bpEstimator != null) {
                                recorded.recM1_A.add(bpEstimator.getLastAmplitude());
                                recorded.recM1_HR.add(bpEstimator.getLastValidHr());
                                recorded.recM1_V2P_relTTP.add(bpEstimator.getLastValleyToPeakRelTTP());
                                recorded.recM1_P2V_relTTP.add(bpEstimator.getLastPeakToValleyRelTTP());
                                recorded.recM1_SBP.add(bpEstimator.getLastSbp());
                                recorded.recM1_DBP.add(bpEstimator.getLastDbp());
                                recorded.recM1_IbiInput.add(bpEstimator.getLastInputIbiMs());
                                recorded.recM1_SmoothedIbi.add(bpEstimator.getLastSmoothedIbiMs());
                                recorded.recM1_UsedSmoothedIbi.add(bpEstimator.getLastUsedSmoothedIbi());
                                recorded.recM1_A_Used.add(bpEstimator.getLastUsedAmplitude());
                                recorded.recM1_HR_Used.add(bpEstimator.getLastUsedHr());
                                recorded.recM1_V2P_relTTP_Used.add(bpEstimator.getLastUsedValleyToPeakRelTTP());
                                recorded.recM1_P2V_relTTP_Used.add(bpEstimator.getLastUsedPeakToValleyRelTTP());
                                recorded.recM1_SBP_Raw.add(bpEstimator.getLastRawSbp());
                                recorded.recM1_DBP_Raw.add(bpEstimator.getLastRawDbp());
                                recorded.recM1_ClampApplied.add(bpEstimator.getLastClampApplied());
                                recorded.recM1_FeatureClampApplied.add(bpEstimator.getLastFeatureClampApplied());
                                recorded.recM1_OutputValid.add(bpEstimator.getLastOutputValid());
                                recorded.recM1_FeatureClampReason.add(bpEstimator.getLastFeatureClampReason());
                                recorded.recM1_RejectReason.add(bpEstimator.getLastRejectReason());
                            } else {
                                recorded.recM1_A.add(0.0);
                                recorded.recM1_HR.add(0.0);
                                recorded.recM1_V2P_relTTP.add(0.0);
                                recorded.recM1_P2V_relTTP.add(0.0);
                                recorded.recM1_SBP.add(0.0);
                                recorded.recM1_DBP.add(0.0);
                                recorded.recM1_IbiInput.add(0.0);
                                recorded.recM1_SmoothedIbi.add(0.0);
                                recorded.recM1_UsedSmoothedIbi.add(0);
                                recorded.recM1_A_Used.add(0.0);
                                recorded.recM1_HR_Used.add(0.0);
                                recorded.recM1_V2P_relTTP_Used.add(0.0);
                                recorded.recM1_P2V_relTTP_Used.add(0.0);
                                recorded.recM1_SBP_Raw.add(0.0);
                                recorded.recM1_DBP_Raw.add(0.0);
                                recorded.recM1_ClampApplied.add(0);
                                recorded.recM1_FeatureClampApplied.add(0);
                                recorded.recM1_OutputValid.add(0);
                                recorded.recM1_FeatureClampReason.add("estimator_missing");
                                recorded.recM1_RejectReason.add("estimator_missing");
                            }
                            
                            // Method2 (SinBP_D) 特徴量
                            if (sinBPDistortion != null) {
                                recorded.recM2_A.add(sinBPDistortion.getCurrentRegressionAmplitude());
                                recorded.recM2_HR.add(sinBPDistortion.getCurrentHR());
                                recorded.recM2_V2P_relTTP.add(sinBPDistortion.getCurrentValleyToPeakRelTTP());
                                recorded.recM2_P2V_relTTP.add(sinBPDistortion.getCurrentPeakToValleyRelTTP());
                                recorded.recM2_E.add(sinBPDistortion.getCurrentDistortion());
                                recorded.recM2_Stiffness.add(sinBPDistortion.getCurrentStiffnessSin());
                                recorded.recM2_SBP.add(sinBPDistortion.getLastSinSBP());
                                recorded.recM2_DBP.add(sinBPDistortion.getLastSinDBP());
                                recorded.recM2_Mean.add(sinBPDistortion.getCurrentMean());
                                recorded.recM2_Phi.add(sinBPDistortion.getCurrentPhi());
                                recorded.recM2_SinPhi.add(sinBPDistortion.getCurrentSinPhi());
                                recorded.recM2_CosPhi.add(sinBPDistortion.getCurrentCosPhi());
                                recorded.recM2_FitA.add(sinBPDistortion.getCurrentFitAComponent());
                                recorded.recM2_FitB.add(sinBPDistortion.getCurrentFitBComponent());
                                recorded.recM2_IbiCurrent.add(sinBPDistortion.getCurrentIBI());
                                recorded.recM2_SmoothedIbi.add(sinBPDistortion.getCurrentSmoothedIbiMs());
                                recorded.recM2_UsedSmoothedIbi.add(sinBPDistortion.getCurrentUsedSmoothedIbi());
                                recorded.recM2_A_Used.add(sinBPDistortion.getCurrentUsedRegressionAmplitude());
                                recorded.recM2_HR_Used.add(sinBPDistortion.getCurrentHR());
                                recorded.recM2_V2P_relTTP_Used.add(sinBPDistortion.getCurrentUsedValleyToPeakRelTTP());
                                recorded.recM2_P2V_relTTP_Used.add(sinBPDistortion.getCurrentUsedPeakToValleyRelTTP());
                                recorded.recM2_E_Used.add(sinBPDistortion.getCurrentUsedDistortion());
                                recorded.recM2_Stiffness_Used.add(sinBPDistortion.getCurrentUsedStiffnessSin());
                                recorded.recM2_BeatSampleCount.add(sinBPDistortion.getCurrentBeatWindowSampleCount());
                                recorded.recM2_BeatMin.add(sinBPDistortion.getCurrentBeatMin());
                                recorded.recM2_BeatMax.add(sinBPDistortion.getCurrentBeatMax());
                                recorded.recM2_BeatRange.add(sinBPDistortion.getCurrentBeatRange());
                                recorded.recM2_BeatStd.add(sinBPDistortion.getCurrentBeatStd());
                                recorded.recM2_SystoleRatio.add(sinBPDistortion.getCurrentSystoleRatio());
                                recorded.recM2_DiastoleRatio.add(sinBPDistortion.getCurrentDiastoleRatio());
                                recorded.recM2_SBP_Raw.add(sinBPDistortion.getCurrentRawSbp());
                                recorded.recM2_DBP_Raw.add(sinBPDistortion.getCurrentRawDbp());
                                recorded.recM2_SBP_Base.add(sinBPDistortion.getCurrentBaseSbp());
                                recorded.recM2_DBP_Base.add(sinBPDistortion.getCurrentBaseDbp());
                                recorded.recM2_SBP_Correction.add(sinBPDistortion.getCurrentSbpCorrection());
                                recorded.recM2_DBP_Correction.add(sinBPDistortion.getCurrentDbpCorrection());
                                recorded.recM2_SBP_AttemptFinal.add(sinBPDistortion.getCurrentConstrainedSbp());
                                recorded.recM2_DBP_AttemptFinal.add(sinBPDistortion.getCurrentConstrainedDbp());
                                recorded.recM2_ConstraintApplied.add(sinBPDistortion.getCurrentConstraintApplied());
                                recorded.recM2_ClampApplied.add(sinBPDistortion.getCurrentClampApplied());
                                recorded.recM2_FeatureClampApplied.add(sinBPDistortion.getCurrentFeatureClampApplied());
                                recorded.recM2_OutputValid.add(sinBPDistortion.getCurrentOutputValid());
                                recorded.recM2_FeatureClampReason.add(sinBPDistortion.getCurrentFeatureClampReason());
                                recorded.recM2_RejectReason.add(sinBPDistortion.getCurrentRejectReason());
                            } else {
                                recorded.recM2_A.add(0.0);
                                recorded.recM2_HR.add(0.0);
                                recorded.recM2_V2P_relTTP.add(0.0);
                                recorded.recM2_P2V_relTTP.add(0.0);
                                recorded.recM2_E.add(0.0);
                                recorded.recM2_Stiffness.add(0.0);
                                recorded.recM2_SBP.add(0.0);
                                recorded.recM2_DBP.add(0.0);
                                recorded.recM2_Mean.add(0.0);
                                recorded.recM2_Phi.add(0.0);
                                recorded.recM2_SinPhi.add(0.0);
                                recorded.recM2_CosPhi.add(1.0);
                                recorded.recM2_FitA.add(0.0);
                                recorded.recM2_FitB.add(0.0);
                                recorded.recM2_IbiCurrent.add(0.0);
                                recorded.recM2_SmoothedIbi.add(0.0);
                                recorded.recM2_UsedSmoothedIbi.add(0);
                                recorded.recM2_A_Used.add(0.0);
                                recorded.recM2_HR_Used.add(0.0);
                                recorded.recM2_V2P_relTTP_Used.add(0.0);
                                recorded.recM2_P2V_relTTP_Used.add(0.0);
                                recorded.recM2_E_Used.add(0.0);
                                recorded.recM2_Stiffness_Used.add(0.0);
                                recorded.recM2_BeatSampleCount.add(0);
                                recorded.recM2_BeatMin.add(0.0);
                                recorded.recM2_BeatMax.add(0.0);
                                recorded.recM2_BeatRange.add(0.0);
                                recorded.recM2_BeatStd.add(0.0);
                                recorded.recM2_SystoleRatio.add(0.0);
                                recorded.recM2_DiastoleRatio.add(0.0);
                                recorded.recM2_SBP_Raw.add(0.0);
                                recorded.recM2_DBP_Raw.add(0.0);
                                recorded.recM2_SBP_Base.add(0.0);
                                recorded.recM2_DBP_Base.add(0.0);
                                recorded.recM2_SBP_Correction.add(0.0);
                                recorded.recM2_DBP_Correction.add(0.0);
                                recorded.recM2_SBP_AttemptFinal.add(0.0);
                                recorded.recM2_DBP_AttemptFinal.add(0.0);
                                recorded.recM2_ConstraintApplied.add(0);
                                recorded.recM2_ClampApplied.add(0);
                                recorded.recM2_FeatureClampApplied.add(0);
                                recorded.recM2_OutputValid.add(0);
                                recorded.recM2_FeatureClampReason.add("estimator_missing");
                                recorded.recM2_RejectReason.add("estimator_missing");
                            }
                            
                            // Method3 (SinBP_M) 特徴量
                            if (sinBPModel != null) {
                                recorded.recM3_A.add(sinBPModel.getCurrentAmplitude());
                                recorded.recM3_HR.add(sinBPModel.getCurrentHR());
                                recorded.recM3_Mean.add(sinBPModel.getCurrentMean());
                                recorded.recM3_Phi.add(sinBPModel.getCurrentPhase());
                                recorded.recM3_SBP.add(sinBPModel.getLastSinSBP());
                                recorded.recM3_DBP.add(sinBPModel.getLastSinDBP());
                                recorded.recM3_SinPhi.add(sinBPModel.getCurrentSinPhi());
                                recorded.recM3_CosPhi.add(sinBPModel.getCurrentCosPhi());
                                recorded.recM3_FitA.add(sinBPModel.getCurrentFitAComponent());
                                recorded.recM3_FitB.add(sinBPModel.getCurrentFitBComponent());
                                recorded.recM3_FitRMSE.add(sinBPModel.getCurrentFitRMSE());
                                recorded.recM3_IbiCurrent.add(sinBPModel.getCurrentIBI());
                                recorded.recM3_SmoothedIbi.add(sinBPModel.getCurrentSmoothedIbiMs());
                                recorded.recM3_UsedSmoothedIbi.add(sinBPModel.getCurrentUsedSmoothedIbi());
                                recorded.recM3_A_Used.add(sinBPModel.getCurrentUsedAmplitude());
                                recorded.recM3_HR_Used.add(sinBPModel.getCurrentHR());
                                recorded.recM3_Mean_Used.add(sinBPModel.getCurrentUsedMean());
                                recorded.recM3_SinPhi_Used.add(sinBPModel.getCurrentUsedSinPhi());
                                recorded.recM3_CosPhi_Used.add(sinBPModel.getCurrentUsedCosPhi());
                                recorded.recM3_BeatSampleCount.add(sinBPModel.getCurrentBeatSampleCount());
                                recorded.recM3_BeatMin.add(sinBPModel.getCurrentBeatMin());
                                recorded.recM3_BeatMax.add(sinBPModel.getCurrentBeatMax());
                                recorded.recM3_BeatRange.add(sinBPModel.getCurrentBeatRange());
                                recorded.recM3_BeatStd.add(sinBPModel.getCurrentBeatStd());
                                recorded.recM3_SystoleRatio.add(sinBPModel.getCurrentSystoleRatio());
                                recorded.recM3_DiastoleRatio.add(sinBPModel.getCurrentDiastoleRatio());
                                recorded.recM3_SBP_Raw.add(sinBPModel.getCurrentRawSbp());
                                recorded.recM3_DBP_Raw.add(sinBPModel.getCurrentRawDbp());
                                recorded.recM3_SBP_AttemptFinal.add(sinBPModel.getCurrentConstrainedSbp());
                                recorded.recM3_DBP_AttemptFinal.add(sinBPModel.getCurrentConstrainedDbp());
                                recorded.recM3_ConstraintApplied.add(sinBPModel.getCurrentConstraintApplied());
                                recorded.recM3_ClampApplied.add(sinBPModel.getCurrentClampApplied());
                                recorded.recM3_FeatureClampApplied.add(sinBPModel.getCurrentFeatureClampApplied());
                                recorded.recM3_OutputValid.add(sinBPModel.getCurrentOutputValid());
                                recorded.recM3_FeatureClampReason.add(sinBPModel.getCurrentFeatureClampReason());
                                recorded.recM3_RejectReason.add(sinBPModel.getCurrentRejectReason());
                            } else {
                                recorded.recM3_A.add(0.0);
                                recorded.recM3_HR.add(0.0);
                                recorded.recM3_Mean.add(0.0);
                                recorded.recM3_Phi.add(0.0);
                                recorded.recM3_SBP.add(0.0);
                                recorded.recM3_DBP.add(0.0);
                                recorded.recM3_SinPhi.add(0.0);
                                recorded.recM3_CosPhi.add(1.0);
                                recorded.recM3_FitA.add(0.0);
                                recorded.recM3_FitB.add(0.0);
                                recorded.recM3_FitRMSE.add(0.0);
                                recorded.recM3_IbiCurrent.add(0.0);
                                recorded.recM3_SmoothedIbi.add(0.0);
                                recorded.recM3_UsedSmoothedIbi.add(0);
                                recorded.recM3_A_Used.add(0.0);
                                recorded.recM3_HR_Used.add(0.0);
                                recorded.recM3_Mean_Used.add(0.0);
                                recorded.recM3_SinPhi_Used.add(0.0);
                                recorded.recM3_CosPhi_Used.add(1.0);
                                recorded.recM3_BeatSampleCount.add(0);
                                recorded.recM3_BeatMin.add(0.0);
                                recorded.recM3_BeatMax.add(0.0);
                                recorded.recM3_BeatRange.add(0.0);
                                recorded.recM3_BeatStd.add(0.0);
                                recorded.recM3_SystoleRatio.add(0.0);
                                recorded.recM3_DiastoleRatio.add(0.0);
                                recorded.recM3_SBP_Raw.add(0.0);
                                recorded.recM3_DBP_Raw.add(0.0);
                                recorded.recM3_SBP_AttemptFinal.add(0.0);
                                recorded.recM3_DBP_AttemptFinal.add(0.0);
                                recorded.recM3_ConstraintApplied.add(0);
                                recorded.recM3_ClampApplied.add(0);
                                recorded.recM3_FeatureClampApplied.add(0);
                                recorded.recM3_OutputValid.add(0);
                                recorded.recM3_FeatureClampReason.add("estimator_missing");
                                recorded.recM3_RejectReason.add("estimator_missing");
                            }

                            emitRealtimeBeatLog(currentTimestamp, beatCounter);
                            autosaveTrainingDataSnapshotIfNeeded();
                        }

                        lp.calculateSmoothedValueRealTime(
                                r.getIbi(), r.getBpmSd());

                        double smI = lp.getLastSmoothedIbi();
                        double smB = (60_000) / smI;

                        recorded.recSmIbi.add(smI);
                        recorded.recSmBpm.add(smB);
                    } else if (isRecordingActive && !isDetectionValid()) {
                        Log.d("GreenValueAnalyzer-ISO", "CSV recording skipped: ISO=" + currentISO);
                    }
                    dispatchOscillometricUiState(oscillometricUiState);
                    // ★ IBIの更新とUI更新は記録状態に関わらず行う (リアルタイム表示のため)
                    IBI = r.getIbi();
                    double currentSmI = lp.getLastSmoothedIbi(); // 記録していなくても平滑化IBIは計算される可能性があるため取得
                    double currentSmB = (currentSmI > 0) ? (60_000 / currentSmI) : 0;

                    updateUi(r.getCorrectedGreenValue(),
                            r.getIbi(), r.getHeartRate(),
                            r.getBpmSd(),
                            // ★ UI表示用の平滑化値は、記録中はその時の最新、記録中でなければ直近の計算値を使う
                            isRecordingActive ? recorded.recSmIbi.isEmpty() ? 0 : recorded.recSmIbi.get(recorded.recSmIbi.size()-1) : currentSmI,
                            isRecordingActive ? recorded.recSmBpm.isEmpty() ? 0 : recorded.recSmBpm.get(recorded.recSmBpm.size()-1) : currentSmB
                    );
                } else {
                    dispatchOscillometricUiState(oscillometricUiState);
                    // ISOが300未満の場合、UI更新のみ行う（検出は停止）
                    Log.d("GreenValueAnalyzer-ISO", "Detection skipped, UI update only: ISO=" + currentISO);
                    
                    // 前回の値を保持してUI更新
                    double currentSmI = lp.getLastSmoothedIbi();
                    double currentSmB = (currentSmI > 0) ? (60_000 / currentSmI) : 0;
                    
                    updateUi(g, IBI, lastValidBpm, lastValidSd, currentSmI, currentSmB);
                }
            }
        }
    }

    private void appendPendingSinWaveRecord(long frameTimestampMs) {
        recorded.recSinWave.add(0.0);
        recorded.recSinAmplitude.add(0.0);
        recorded.recSinMean.add(0.0);
        recorded.recSinIBI.add(0.0);
        recorded.recSinTs.add(frameTimestampMs);
    }

    private void backfillCompletedSinWaveRecords() {
        if (sinBPDistortion == null || !sinBPDistortion.hasIdealCurve()) {
            return;
        }

        long startTime = sinBPDistortion.getIdealCurveStartTime();
        long endTime = sinBPDistortion.getIdealCurveEndTime();
        if (startTime <= 0 || endTime <= startTime || endTime == lastRecordedSinCurveEndTime) {
            return;
        }

        double minGreen = Double.POSITIVE_INFINITY;
        double maxGreen = Double.NEGATIVE_INFINITY;
        double minIdeal = Double.POSITIVE_INFINITY;
        double maxIdeal = Double.NEGATIVE_INFINITY;
        int validCount = 0;

        int size = Math.min(Math.min(recorded.recValTs.size(), recorded.recValue.size()), recorded.recSinWave.size());
        for (int i = 0; i < size; i++) {
            long timestamp = recorded.recValTs.get(i);
            if (timestamp < startTime || timestamp > endTime) {
                continue;
            }
            double idealValue = getOffsetIdealCurveValue(timestamp, startTime, endTime);
            if (Double.isNaN(idealValue)) {
                continue;
            }
            double greenValue = recorded.recValue.get(i);
            minGreen = Math.min(minGreen, greenValue);
            maxGreen = Math.max(maxGreen, greenValue);
            minIdeal = Math.min(minIdeal, idealValue);
            maxIdeal = Math.max(maxIdeal, idealValue);
            validCount++;
        }

        if (validCount == 0) {
            lastRecordedSinCurveEndTime = endTime;
            return;
        }

        boolean canScale = maxGreen > minGreen && maxIdeal > minIdeal;
        for (int i = 0; i < size; i++) {
            long timestamp = recorded.recValTs.get(i);
            if (timestamp < startTime || timestamp > endTime) {
                continue;
            }
            double idealValue = getOffsetIdealCurveValue(timestamp, startTime, endTime);
            if (Double.isNaN(idealValue)) {
                continue;
            }
            double alignedValue = canScale
                    ? minGreen + (idealValue - minIdeal) * (maxGreen - minGreen) / (maxIdeal - minIdeal)
                    : idealValue;
            recorded.recSinWave.set(i, alignedValue);
            recorded.recSinAmplitude.set(i, sinBPDistortion.getCurrentAmplitude());
            recorded.recSinMean.set(i, sinBPDistortion.getCurrentMean());
            recorded.recSinIBI.set(i, sinBPDistortion.getCurrentIBI());
            recorded.recSinTs.set(i, timestamp);
        }

        lastRecordedSinCurveEndTime = endTime;
        Log.d("GreenValueAnalyzer-SinSync", String.format(Locale.getDefault(),
                "Backfilled SinWave: timeRange=[%d-%d], samples=%d, scaled=%b",
                startTime, endTime, validCount, canScale));
    }

    private double getOffsetIdealCurveValue(long timestamp, long startTime, long endTime) {
        long duration = endTime - startTime;
        if (duration <= 0) {
            return Double.NaN;
        }
        double relativePosition = (timestamp - startTime) / (double) duration;
        return sinBPDistortion.getIdealCurveValueByRelativePosition(
                wrapRelativePosition(relativePosition + sinPhaseOffset));
    }

    private double wrapRelativePosition(double relativePosition) {
        double wrapped = relativePosition % 1.0;
        return wrapped < 0.0 ? wrapped + 1.0 : wrapped;
    }


    private YuvMeans getRoiYuvMeans(Image img) {
        // YUV_420_888 is Y + Cb + Cr.  The camera output is averaged in YUV
        // first, then converted with the Android limited-range BT.601 matrix.
        // This avoids the old bug that treated the Cb plane as RGB green.
        Image.Plane[] planes = img.getPlanes();
        ByteBuffer yBuffer = planes[0].getBuffer();
        ByteBuffer uBuffer = planes[1].getBuffer();
        ByteBuffer vBuffer = planes[2].getBuffer();
        int width = img.getWidth();
        int height = img.getHeight();
        int xStart = (int) (width * ROI_CENTER_INSET_RATIO);
        int xEnd = width - xStart;
        int yStart = (int) (height * ROI_CENTER_INSET_RATIO);
        int yEnd = height - yStart;

        double ySum = 0.0;
        double uSum = 0.0;
        double vSum = 0.0;
        int count = 0;

        for (int y = yStart; y < yEnd; y += ROI_SAMPLE_STRIDE) {
            for (int x = xStart; x < xEnd; x += ROI_SAMPLE_STRIDE) {
                int yIndex = y * planes[0].getRowStride() + x * planes[0].getPixelStride();
                int uIndex = (y / 2) * planes[1].getRowStride() + (x / 2) * planes[1].getPixelStride();
                int vIndex = (y / 2) * planes[2].getRowStride() + (x / 2) * planes[2].getPixelStride();
                if (yIndex >= yBuffer.limit() || uIndex >= uBuffer.limit() || vIndex >= vBuffer.limit()) {
                    continue;
                }

                ySum += yBuffer.get(yIndex) & 0xFF;
                uSum += uBuffer.get(uIndex) & 0xFF;
                vSum += vBuffer.get(vIndex) & 0xFF;
                count++;
            }
        }

        if (count == 0) {
            return new YuvMeans(0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
        }
        double yMean = ySum / count;
        double uMean = uSum / count;
        double vMean = vSum / count;
        double c = yMean - 16.0;
        double d = uMean - 128.0;
        double e = vMean - 128.0;
        double rMean = clampColor((298.0 * c + 409.0 * e) / 256.0);
        double gMean = clampColor((298.0 * c - 100.0 * d - 208.0 * e) / 256.0);
        double bMean = clampColor((298.0 * c + 516.0 * d) / 256.0);
        return new YuvMeans(yMean, uMean, vMean, rMean, gMean, bMean);
    }

    private double clampColor(double value) {
        return Math.max(0.0, Math.min(255.0, value));
    }

    private double updateGreenBaseline(double greenValue) {
        if (!greenBaselineInitialized) {
            greenBaseline = greenValue;
            greenBaselineInitialized = true;
        } else {
            greenBaseline += GREEN_BASELINE_ALPHA * (greenValue - greenBaseline);
        }
        return greenBaseline;
    }

    private TouchFrameSnapshot getLatestTouchSnapshot() {
        synchronized (touchStateLock) {
            return latestTouchSnapshot;
        }
    }

    private OscillometricUiState updateOscillometricStateAndRecordFrame(
            long frameTimestampMs,
            double greenValue,
            double rawGreen,
            YuvMeans yuvMeans,
            TouchFrameSnapshot touchSnapshot) {
        double dcGreen = updateGreenBaseline(greenValue);
        OscillometricUiState state = buildOscillometricUiState(
                frameTimestampMs,
                greenValue,
                dcGreen,
                yuvMeans,
                touchSnapshot,
                true);
        recordWaveFrame(frameTimestampMs, greenValue, rawGreen, yuvMeans, touchSnapshot, state);
        return state;
    }

    private OscillometricUiState buildOscillometricUiState(
            long frameTimestampMs,
            double greenValue,
            double dcGreen,
            YuvMeans yuvMeans,
            TouchFrameSnapshot touchSnapshot,
            boolean advancePhase) {
        double amplitude = 0.0;
        if (bpEstimator != null) {
            amplitude = Math.max(amplitude, bpEstimator.getLastAmplitude());
        }
        if (sinBPDistortion != null) {
            amplitude = Math.max(amplitude, sinBPDistortion.getCurrentRegressionAmplitude());
        }
        amplitude = Math.max(amplitude, Math.abs(greenValue - dcGreen));
        amplitude = Math.max(amplitude, pulseAmplitudeWindow.add(frameTimestampMs, greenValue));

        boolean amplitudePassed = amplitude >= QUALITY_GATE_PPG_AMPLITUDE_THRESHOLD;
        // WHY: 露出判定は画面光の外周ではなく、指が覆う中心ROIのY輝度で見る。暗すぎ/明るすぎを分けて原因表示する。
        String exposureStatus = getExposureStatus(yuvMeans.yMean);
        boolean exposurePassed = "OK".equals(exposureStatus);
        // WHY: 見た目と同じ半楕円だけを品質ゲートの位置OKにして、直線上辺より上のtouchを混ぜない。
        boolean positionPassed = touchSnapshot.valid
                && isInsideTouchTargetHalfEllipse(touchSnapshot.cx, touchSnapshot.cy);
        String areaStatus = getContactAreaStatus(touchSnapshot.contactArea, touchSnapshot.valid);
        boolean areaPassed = "OK".equals(areaStatus);
        boolean touchPassed = touchSnapshot.valid;
        // WHY: 接触面積/位置判定が不安定で配置phase0が通らず実験が始まらない。品質判定はPPG拍動(amplitude)＋露出のみに簡素化する。
        //      position/area/touch は記録・表示用に算出は残し、通過条件からのみ外す。
        boolean qualityPassed = amplitudePassed && exposurePassed;

        if (advancePhase) {
            advancePhaseState(frameTimestampMs, qualityPassed, touchSnapshot);
        }

        lastAmplitudeGatePassed = amplitudePassed;
        lastExposureGatePassed = exposurePassed;
        lastPositionGatePassed = positionPassed;
        lastAreaGatePassed = areaPassed;
        lastQualityGatePassed = qualityPassed;

        return new OscillometricUiState(
                currentPhase,
                getCurrentPressTarget(frameTimestampMs),
                computeCurrentPressProgress(touchSnapshot.contactArea),
                touchSnapshot.contactArea,
                touchSnapshot.rawContactArea,
                touchSnapshot.inZoneContactArea,
                yuvMeans.yMean,
                yuvMeans.uMean,
                yuvMeans.vMean,
                touchSnapshot.pressure,
                touchSnapshot.cx,
                touchSnapshot.cy,
                touchSnapshot.major,
                touchSnapshot.minor,
                greenValue,
                dcGreen,
                qualityPassed,
                amplitudePassed,
                exposurePassed,
                exposureStatus,
                positionPassed,
                areaPassed,
                areaStatus,
                touchSnapshot.valid,
                getPhaseRemainingMs(frameTimestampMs, qualityPassed),
                imuRecorder.getAccelerometerSampleRateHintHz(),
                imuRecorder.getLastBurstAccelAcRms());
    }

    private String getContactAreaStatus(double contactArea, boolean touchValid) {
        if (!touchValid || contactArea <= 0.0) {
            return "基準以下";
        }
        if (contactArea < CONTACT_AREA_BASELINE) {
            return "基準以下";
        }
        if (contactArea > CONTACT_AREA_MAX) {
            return "大きすぎ";
        }
        return "OK";
    }

    private String getExposureStatus(double yMean) {
        if (yMean < QUALITY_GATE_MIN_Y_THRESHOLD) {
            return "暗すぎ";
        }
        if (yMean > QUALITY_GATE_MAX_Y_THRESHOLD) {
            return "明るすぎ(指浮き)";
        }
        return "OK";
    }

    private synchronized void advancePhaseState(long frameTimestampMs, boolean qualityPassed, TouchFrameSnapshot touchSnapshot) {
        if (!isRecordingActive && !testModeActive) {
            return;
        }
        if (currentPhase == PHASE_PLACEMENT) {
            if (forcedPhaseTimelineEnabled) {
                // WHY: PC駆動の自己検証では指なしデスク上でphase2のバースト/保存経路を検査するため、品質ゲートだけを迂回する。
                if (currentPhaseStartMs > 0L
                        && frameTimestampMs - currentPhaseStartMs >= getActivePlacementDurationMs()) {
                    setCurrentPhase(PHASE_REST, frameTimestampMs);
                }
            } else if (qualityPassed || (qualityGateStableStartMs > 0L
                    && frameTimestampMs - lastQualityPassedMs < QUALITY_GATE_GRACE_MS)) {
                if (qualityPassed) {
                    lastQualityPassedMs = frameTimestampMs;
                }
                if (qualityGateStableStartMs <= 0L) {
                    qualityGateStableStartMs = frameTimestampMs;
                    if (phaseEvents != null) {
                        phaseEvents.placementCountdownChanged(qualityGateStableStartMs);
                    }
                } else if (frameTimestampMs - qualityGateStableStartMs >= getActivePlacementDurationMs()) {
                    setCurrentPhase(PHASE_REST, frameTimestampMs);
                }
            } else if (qualityGateStableStartMs != 0L) {
                qualityGateStableStartMs = 0L;
                if (phaseEvents != null) {
                    phaseEvents.placementCountdownChanged(0L);
                }
            }
            return;
        }

        long phaseElapsedMs = frameTimestampMs - currentPhaseStartMs;
        if (currentPhase == PHASE_REST && phaseElapsedMs >= getActiveRestDurationMs()) {
            setCurrentPhase(PHASE_COLD, frameTimestampMs);
        } else if (currentPhase == PHASE_COLD && phaseElapsedMs >= getActiveColdDurationMs()) {
            setCurrentPhase(PHASE_RECOVERY, frameTimestampMs);
        } else if (currentPhase == PHASE_RECOVERY && phaseElapsedMs >= getActiveRecoveryDurationMs()) {
            phaseEndTimesMs[PHASE_RECOVERY] = frameTimestampMs;
            if (phaseEvents != null) {
                phaseEvents.protocolCompleted(frameTimestampMs);
            }
            notifyMeasurementLockReleasedIfNeeded();
            notifyForcedPhaseTimelineCompletedIfNeeded();
        }
    }

    private void notifyForcedPhaseTimelineCompletedIfNeeded() {
        // WHY: 通常の品質ゲート経路でもrecovery完了後はPC吸い出し可能な保存完了まで進める。
        if ((forcedPhaseTimelineEnabled && !forcedPhaseAutoStop) || forcedPhaseCompletionNotified) {
            return;
        }
        forcedPhaseCompletionNotified = true;
        ForcedPhaseCompletionListener listener = forcedPhaseCompletionListener;
        if (listener != null && phaseEvents != null) {
            listener.onForcedPhaseTimelineCompleted(phaseEvents.recordingId());
        }
    }

    private void notifyMeasurementLockRequestedIfNeeded() {
        if (measurementLockRequested) {
            return;
        }
        measurementLockRequested = true;
        ForcedPhaseCompletionListener listener = forcedPhaseCompletionListener;
        if (listener != null) {
            listener.onMeasurementLockRequested();
        }
    }

    private void notifyMeasurementLockReleasedIfNeeded() {
        if (!measurementLockRequested) {
            return;
        }
        measurementLockRequested = false;
        ForcedPhaseCompletionListener listener = forcedPhaseCompletionListener;
        if (listener != null) {
            listener.onMeasurementLockReleased();
        }
    }

    private void setCurrentPhase(int newPhase, long timestampMs) {
        int previousPhase = currentPhase;
        if (currentPhase >= 0 && currentPhase < phaseEndTimesMs.length && phaseStartTimesMs[currentPhase] >= 0L) {
            phaseEndTimesMs[currentPhase] = timestampMs;
        }
        currentPhase = newPhase;
        currentPhaseStartMs = timestampMs;
        if (newPhase >= 0 && newPhase < phaseStartTimesMs.length && phaseStartTimesMs[newPhase] < 0L) {
            phaseStartTimesMs[newPhase] = timestampMs;
        }
        if (phaseEvents != null) {
            phaseEvents.phaseChanged(newPhase, timestampMs, getActivePhaseDurationMs(newPhase),
                    newPhase == PHASE_PLACEMENT && forcedPhaseTimelineEnabled);
        }
        // During the measurement phases the motor is kept continuously on.
        // In mode 11 this is an active excitation input: the IMU response is
        // recorded as a fingertip/phone vibration-response proxy (VSE), never
        // as chest SCG.  Placement remains vibration-free for stable contact.
        if (newPhase == PHASE_REST || newPhase == PHASE_COLD || newPhase == PHASE_RECOVERY) {
            vibrationBurstController.startContinuous(); // 冪等：rest→cold→recoveryで途切れない
        } else {
            vibrationBurstController.stop();
        }
        if (previousPhase == PHASE_PLACEMENT && newPhase == PHASE_REST) {
            if (vibrationBurstController.isRunning()) {
                emitRealtimeVibrationStartLog(timestampMs);
            }
            // WHY: 品質ゲート通過後の本計測中だけ通知シェード誤操作を防ぐ。
            notifyMeasurementLockRequestedIfNeeded();
        } else if (newPhase == PHASE_PLACEMENT) {
            // WHY: 配置待ちへ戻ったら本計測外なので画面固定を残さない。
            notifyMeasurementLockReleasedIfNeeded();
        }
    }

    private long getActivePhaseDurationMs(int phase) {
        switch (phase) {
            case PHASE_PLACEMENT:
                return getActivePlacementDurationMs();
            case PHASE_REST:
                return getActiveRestDurationMs();
            case PHASE_COLD:
                return getActiveColdDurationMs();
            case PHASE_RECOVERY:
                return getActiveRecoveryDurationMs();
            default:
                throw new IllegalArgumentException("Unknown phase " + phase);
        }
    }

    private void finalizeCurrentPhase(long timestampMs) {
        if (currentPhase >= 0 && currentPhase < phaseEndTimesMs.length) {
            phaseEndTimesMs[currentPhase] = timestampMs;
        }
        vibrationBurstController.stop();
        notifyMeasurementLockReleasedIfNeeded();
    }

    private int getCurrentPhaseForImu() {
        return currentPhase;
    }

    private double getCurrentPressTarget(long frameTimestampMs) {
        long phaseElapsedMs = Math.max(0L, frameTimestampMs - currentPhaseStartMs);
        if (currentPhase == PHASE_COLD) {
            return clamp01(phaseElapsedMs / (double) getActiveColdDurationMs());
        }
        if (currentPhase == PHASE_RECOVERY) {
            return clamp01(1.0 - phaseElapsedMs / (double) getActiveRecoveryDurationMs());
        }
        return 0.0;
    }

    private long getPhaseRemainingMs(long frameTimestampMs, boolean qualityPassed) {
        long phaseElapsedMs = Math.max(0L, frameTimestampMs - currentPhaseStartMs);
        if (currentPhase == PHASE_PLACEMENT) {
            if (forcedPhaseTimelineEnabled) {
                return Math.max(0L, getActivePlacementDurationMs() - phaseElapsedMs);
            }
            if (qualityGateStableStartMs <= 0L) {  // a weak frame within the grace keeps counting down
                return getActivePlacementDurationMs();
            }
            return Math.max(0L, getActivePlacementDurationMs() - (frameTimestampMs - qualityGateStableStartMs));
        }
        if (currentPhase == PHASE_REST) {
            return Math.max(0L, getActiveRestDurationMs() - phaseElapsedMs);
        }
        if (currentPhase == PHASE_COLD) {
            return Math.max(0L, getActiveColdDurationMs() - phaseElapsedMs);
        }
        if (currentPhase == PHASE_RECOVERY) {
            return Math.max(0L, getActiveRecoveryDurationMs() - phaseElapsedMs);
        }
        return 0L;
    }

    private double computeCurrentPressProgress(double contactArea) {
        double denominator = CONTACT_AREA_FULL - CONTACT_AREA_BASELINE;
        if (denominator <= 0.0) {
            return 0.0;
        }
        return clamp01((contactArea - CONTACT_AREA_BASELINE) / denominator);
    }

    private void recordWaveFrame(
            long frameTimestampMs,
            double greenValue,
            double rawGreen,
            YuvMeans yuvMeans,
            TouchFrameSnapshot touchSnapshot,
            OscillometricUiState state) {
        recorded.recValue.add(greenValue);
        // WHY: 脈位相解析では Logic の正規化・平滑化後ではなく、復元したG_mean生値の時計が必要。
        recorded.recGreenRaw.add(rawGreen);
        recorded.recValTs.add(frameTimestampMs);
        recorded.recYMean.add(yuvMeans.yMean);
        recorded.recUMean.add(yuvMeans.uMean);
        recorded.recVMean.add(yuvMeans.vMean);
        recorded.recRMean.add(yuvMeans.rMean);
        recorded.recGMean.add(yuvMeans.gMean);
        recorded.recBMean.add(yuvMeans.bMean);
        recorded.recContactArea.add(touchSnapshot.contactArea);
        recorded.recTouchPressure.add(touchSnapshot.pressure);
        recorded.recTouchCx.add(touchSnapshot.cx);
        recorded.recTouchCy.add(touchSnapshot.cy);
        recorded.recTouchMajor.add(touchSnapshot.major);
        recorded.recTouchMinor.add(touchSnapshot.minor);
        recorded.recTouchValid.add(touchSnapshot.valid ? 1 : 0);
        recorded.recPhase.add(state.phase);
        recorded.recPressTarget.add(state.pressTarget);
        recorded.recElapsedNs.add(currentFrameElapsedNs > 0L
                ? currentFrameElapsedNs
                : SystemClock.elapsedRealtimeNanos());
        recorded.recCallbackElapsedNs.add(currentFrameCallbackElapsedNs > 0L
                ? currentFrameCallbackElapsedNs
                : SystemClock.elapsedRealtimeNanos());
        recorded.recVibState.add(vibrationBurstController.getVibState());
        recorded.recBurstId.add(vibrationBurstController.getBurstId());

        // SinWave は後段で拍区間に合わせて埋め戻すため、フレーム時点ではプレースホルダを積む。
        appendPendingSinWaveRecord(frameTimestampMs);
        backfillCompletedSinWaveRecords();
    }

    private void appendBeatContextMetrics() {
        int rangeEnd = recorded.recValue.size();
        recorded.recBeatMedianContactArea.add(computeMedian(recorded.recContactArea, lastBeatFrameIndex, rangeEnd));
        recorded.recBeatMedianTouchPressure.add(computeMedian(recorded.recTouchPressure, lastBeatFrameIndex, rangeEnd));
        recorded.recBeatMedianYMean.add(computeMedian(recorded.recYMean, lastBeatFrameIndex, rangeEnd));
        recorded.recBeatMedianUMean.add(computeMedian(recorded.recUMean, lastBeatFrameIndex, rangeEnd));
        recorded.recBeatMedianVMean.add(computeMedian(recorded.recVMean, lastBeatFrameIndex, rangeEnd));
        recorded.recBeatPhase.add(computeLatestPhase(lastBeatFrameIndex, rangeEnd));
        lastBeatFrameIndex = rangeEnd;
    }

    private double computeMedian(List<Double> values, int startInclusive, int endExclusive) {
        if (values == null || values.isEmpty() || startInclusive >= endExclusive) {
            return 0.0;
        }
        int safeStart = Math.max(0, startInclusive);
        int safeEnd = Math.min(values.size(), endExclusive);
        if (safeStart >= safeEnd) {
            return 0.0;
        }
        List<Double> window = new ArrayList<>(safeEnd - safeStart);
        for (int i = safeStart; i < safeEnd; i++) {
            Double value = values.get(i);
            if (value != null && Double.isFinite(value)) {
                window.add(value);
            }
        }
        if (window.isEmpty()) {
            return 0.0;
        }
        Collections.sort(window);
        int middle = window.size() / 2;
        if ((window.size() & 1) == 1) {
            return window.get(middle);
        }
        return (window.get(middle - 1) + window.get(middle)) / 2.0;
    }

    private int computeLatestPhase(int startInclusive, int endExclusive) {
        if (recorded.recPhase.isEmpty()) {
            return currentPhase;
        }
        int safeEnd = Math.min(recorded.recPhase.size(), endExclusive);
        if (safeEnd <= 0) {
            return currentPhase;
        }
        int index = Math.max(0, safeEnd - 1);
        return recorded.recPhase.get(index);
    }

    private void dispatchOscillometricUiState(OscillometricUiState state) {
        if (state == null || oscillometricUiCallback == null) {
            return;
        }
        if (System.currentTimeMillis() - lastUiStateDispatchMs < UI_STATE_UPDATE_INTERVAL_MS) {
            return;
        }
        lastUiStateDispatchMs = System.currentTimeMillis();
        ui.post(() -> {
            if (oscillometricUiCallback != null) {
                oscillometricUiCallback.onOscillometricUiUpdated(state);
            }
        });
    }

    private double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private float dpToPx(float dp) {
        return dp * ctx.getResources().getDisplayMetrics().density;
    }

    // ===== UI更新 =====
    private void updateUi(double v, double ibi,
                          double hr, double sd,
                          double smI, double smB) {
        ui.post(() -> {
            if (chart == null) {
                return;
            }
            // テキストの更新
            tvValue.setText(String.format("Value : %.2f", v));
            tvIbi.setText(  String.format("IBI : %.2f", ibi));
            tvHr.setText(   String.format("HeartRate : %.2f", hr));
            tvSd.setText(   String.format("BPMSD : %.2f", sd));
            tvSmIbi.setText(String.format("IBI(Smooth) : %.2f", smI));
            tvSmHr.setText(String.format("HR(Smooth) : %.2f", smB));

            // グラフデータの更新
            if (entries.size() > 100) {
                entries.remove(0);
                // 理想曲線のエントリーも削除（チャートのスクロールに対応）
                // ただし、理想曲線は新しい拍が検出された時に追加されるため、ここでは削除のみ
                if (!idealCurveEntries.isEmpty()) {
                    idealCurveEntries.remove(0);
                }
                // X座標を再設定
                for (int i = 0; i < entries.size(); i++) {
                    entries.get(i).setX(i);
                    if (i < idealCurveEntries.size()) {
                        idealCurveEntries.get(i).setX(i);
                    }
                }
                // 末尾の最新理想値を更新
                lastIdealValue = Float.NaN;
                for (int i = idealCurveEntries.size() - 1; i >= 0; i--) {
                    float candidate = idealCurveEntries.get(i).getY();
                    if (!Float.isNaN(candidate)) {
                        lastIdealValue = candidate;
                        break;
                    }
                }
            }
            entries.add(new Entry(entries.size(), (float) v));
            
            // idealCurveEntriesのサイズをentriesと一致させる（新しいエントリーが追加された時）
            while (idealCurveEntries.size() < entries.size()) {
                float initialIdealValue = Float.NaN;
                if (!lastIdealWaveform.isEmpty()) {
                    initialIdealValue = lastIdealWaveform.get(lastIdealWaveformCursor);
                    lastIdealWaveformCursor = (lastIdealWaveformCursor + 1) % lastIdealWaveform.size();
                } else if (!Float.isNaN(lastIdealValue)) {
                    initialIdealValue = lastIdealValue;
                }
                idealCurveEntries.add(new Entry(idealCurveEntries.size(), initialIdealValue));
            }
            
            // 理想曲線の更新（新しい拍が検出された時に追加）
            updateIdealCurve();

            // 同時刻のrPPGとSin近似値をログ出力
            if (!entries.isEmpty() && !idealCurveEntries.isEmpty()) {
                int lastIndex = entries.size() - 1;
                if (lastIndex >= 0 && lastIndex < entries.size() && lastIndex < idealCurveEntries.size()) {
                    float rppgValue = entries.get(lastIndex).getY();
                    float sinValue = idealCurveEntries.get(lastIndex).getY();
                    if (!Float.isNaN(sinValue)) {
                        Log.d("rPPG-SinComparison", String.format(Locale.getDefault(),
                                "Index=%d: rPPG=%.2f, SinApprox=%.2f, diff=%.2f, phaseOffset=%.4f",
                                lastIndex, rppgValue, sinValue, Math.abs(rppgValue - sinValue), sinPhaseOffset));
                    } else {
                        Log.d("rPPG-SinComparison", String.format(Locale.getDefault(),
                                "Index=%d: rPPG=%.2f, SinApprox=NaN, phaseOffset=%.4f",
                                lastIndex, rppgValue, sinPhaseOffset));
                    }
                }
            }

            // Y軸の最小/最大を自動調整し、目盛りラベルと軸線を表示
            float minY = entries.stream().map(Entry::getY).min(Float::compare).orElse(0f);
            float maxY = entries.stream().map(Entry::getY).max(Float::compare).orElse(255f);
            float margin = 10f;
            YAxis yAxis = chart.getAxisLeft();
            yAxis.setAxisMinimum(minY - margin);
            yAxis.setAxisMaximum(maxY + margin);
            yAxis.setDrawLabels(true);
            yAxis.setDrawAxisLine(true);
            yAxis.setTextColor(ContextCompat.getColor(ctx, R.color.white));  // 目盛りの文字色を白に

            // X軸の目盛りラベルと軸線を再表示
            XAxis xAxis = chart.getXAxis();
            xAxis.setDrawLabels(true);
            xAxis.setDrawAxisLine(true);
            xAxis.setPosition(XAxis.XAxisPosition.BOTTOM);
            xAxis.setDrawGridLines(false);
            xAxis.setTextColor(ContextCompat.getColor(ctx, R.color.white));  // 目盛りの文字色を白に

            // チャート更新
            dataSet.notifyDataSetChanged();
            
            // 理想曲線のエントリー数を確認（デバッグ用）
            int nonNaNCount = 0;
            int firstNonNaNIndex = -1;
            int lastNonNaNIndex = -1;
            for (int i = 0; i < idealCurveEntries.size(); i++) {
                Entry entry = idealCurveEntries.get(i);
                if (!Float.isNaN(entry.getY())) {
                    nonNaNCount++;
                    if (firstNonNaNIndex == -1) {
                        firstNonNaNIndex = i;
                    }
                    lastNonNaNIndex = i;
                }
            }
            
            // デバッグログ（毎回出力）
            if (nonNaNCount > 0) {
                Log.d("IdealCurve-UI", String.format(Locale.getDefault(),
                        "UI Update: idealCurveEntries.size()=%d, nonNaNCount=%d, range=[%d-%d], needsRefresh=%b",
                        idealCurveEntries.size(), nonNaNCount, firstNonNaNIndex, lastNonNaNIndex, idealCurveNeedsRefresh));
                
                // 最初と最後の数点の値を確認
                if (firstNonNaNIndex >= 0 && lastNonNaNIndex >= 0) {
                    int sampleCount = Math.min(5, nonNaNCount);
                    for (int i = 0; i < sampleCount && firstNonNaNIndex + i <= lastNonNaNIndex; i++) {
                        Entry entry = idealCurveEntries.get(firstNonNaNIndex + i);
                        Log.d("IdealCurve-UI", String.format(Locale.getDefault(),
                                "  Entry[%d]: x=%.1f, y=%.2f", firstNonNaNIndex + i, entry.getX(), entry.getY()));
                    }
                }
            }
            
            // 理想曲線のデータセット更新（Entryのy値は既にupdateIdealCurve()で更新済み）
            // LineDataSetはコンストラクタで渡したList<Entry>を参照しているため、
            // Entryのy値を直接更新してnotifyDataSetChanged()を呼べば更新される
            if (idealCurveNeedsRefresh && nonNaNCount > 0) {
                Log.d("IdealCurve-UI", String.format(Locale.getDefault(),
                        "Ideal curve data updated: idealCurveEntries.size()=%d, nonNaNCount=%d, range=[%d-%d]",
                        idealCurveEntries.size(), nonNaNCount, firstNonNaNIndex, lastNonNaNIndex));
                idealCurveNeedsRefresh = false;
            }
            
            // データセットの状態を確認
            int datasetEntryCount = idealCurveDataSet.getEntryCount();
            int datasetNonNaNCount = 0;
            if (datasetEntryCount > 0) {
                for (int i = 0; i < datasetEntryCount; i++) {
                    Entry entry = idealCurveDataSet.getEntryForIndex(i);
                    if (entry != null && !Float.isNaN(entry.getY())) {
                        datasetNonNaNCount++;
                    }
                }
            }
            
            if (nonNaNCount > 0) {
                Log.d("IdealCurve-Dataset", String.format(Locale.getDefault(),
                        "Dataset state: idealCurveEntries.size()=%d, nonNaNCount=%d, datasetEntryCount=%d, datasetNonNaNCount=%d",
                        idealCurveEntries.size(), nonNaNCount, datasetEntryCount, datasetNonNaNCount));
                
                if (datasetEntryCount != idealCurveEntries.size()) {
                    Log.w("IdealCurve-Dataset", String.format(Locale.getDefault(),
                            "WARNING: Size mismatch! idealCurveEntries.size()=%d, datasetEntryCount=%d",
                            idealCurveEntries.size(), datasetEntryCount));
                }
                
                if (datasetNonNaNCount != nonNaNCount) {
                    Log.w("IdealCurve-Dataset", String.format(Locale.getDefault(),
                            "WARNING: Non-NaN count mismatch! idealCurveEntries nonNaN=%d, dataset nonNaN=%d",
                            nonNaNCount, datasetNonNaNCount));
                }
            }
            
            idealCurveDataSet.notifyDataSetChanged();
            data.notifyDataChanged();
            chart.notifyDataSetChanged();
            
            // 凡例が表示されていることを確認
            if (!chart.getLegend().isEnabled()) {
                chart.getLegend().setEnabled(true);
            }
            
            chart.setVisibleXRangeMaximum(200);
            chart.moveViewToX(data.getEntryCount());
            chart.invalidate();
            
        });
    }
    
    /**
     * 理想曲線を更新（拍ごとにrPPGとSIN近似を1対1で対応させる）
     * 新しい拍が検出された時だけ理想曲線を更新し、その後のフレームでは既存のデータを保持する
     */
    private void updateIdealCurve() {
        // 理想曲線のデータが削除される前に、有効なエントリー数を確認
        int nonNaNCountBefore = 0;
        for (Entry entry : idealCurveEntries) {
            if (!Float.isNaN(entry.getY())) {
                nonNaNCountBefore++;
            }
        }
        
        // X座標を設定（常に更新）
        // 注意: idealCurveEntriesのサイズは、updateUi()でentriesと一緒に調整されるため、
        // ここではサイズ調整を行わない（新しい拍が検出された時に追加する）
        for (int i = 0; i < idealCurveEntries.size(); i++) {
            idealCurveEntries.get(i).setX(i);
        }
        
        // 理想曲線がない場合はNaNで埋める
        if (sinBPDistortion == null || !sinBPDistortion.hasIdealCurve()) {
            // 新しい拍が検出されていない場合は、既存のデータを保持（上書きしない）
            return;
        }
        
        // 理想曲線の終了時刻を取得
        long idealEndTime = sinBPDistortion.getIdealCurveEndTime();
        
        // 新しい拍が検出されたかチェック
        boolean newBeatDetected = (idealEndTime != lastIdealEndTime && idealEndTime > 0);
        
        // 理想曲線のデータが削除された後に、有効なエントリー数を確認
        int nonNaNCountAfter = 0;
        for (Entry entry : idealCurveEntries) {
            if (!Float.isNaN(entry.getY())) {
                nonNaNCountAfter++;
            }
        }
        
        Log.d("IdealCurve", String.format(Locale.getDefault(),
                "updateIdealCurve: entries.size()=%d, idealCurveEntries.size()=%d, idealEndTime=%d, lastIdealEndTime=%d, newBeatDetected=%b, nonNaNBefore=%d, nonNaNAfter=%d",
                entries.size(), idealCurveEntries.size(), idealEndTime, lastIdealEndTime, newBeatDetected, nonNaNCountBefore, nonNaNCountAfter));
        
        if (newBeatDetected) {
            // 新しい拍が検出された場合のみ、その拍の理想曲線を生成
            int beatSampleCount = sinBPDistortion.getCurrentBeatSampleCount();
            
            if (beatSampleCount > 0 && beatSampleCount <= entries.size()) {
                lastIdealWaveform.clear();
                lastIdealWaveformCursor = 0;

                // 拍の範囲を計算（最新のエントリーから逆算）
                int beatStartIndex = Math.max(0, entries.size() - beatSampleCount);
                int beatEndIndex = entries.size() - 1;
                
                Log.d("IdealCurve", String.format(Locale.getDefault(),
                        "New beat: beatRange=[%d-%d], sampleCount=%d, entries.size()=%d",
                        beatStartIndex, beatEndIndex, beatSampleCount, entries.size()));
                
                // その拍のrPPGデータの範囲を取得
                float minRppg = Float.MAX_VALUE;
                float maxRppg = Float.MIN_VALUE;
                for (int j = beatStartIndex; j <= beatEndIndex && j < entries.size(); j++) {
                    float rppgValue = entries.get(j).getY();
                    minRppg = Math.min(minRppg, rppgValue);
                    maxRppg = Math.max(maxRppg, rppgValue);
                }
                
                // 理想曲線の値の範囲を取得
                double minIdeal = Double.MAX_VALUE;
                double maxIdeal = Double.MIN_VALUE;
                for (int j = 0; j < beatSampleCount; j++) {
                    double relativePos = (double) j / Math.max(1, beatSampleCount - 1);
                    double testValue = sinBPDistortion.getIdealCurveValueByRelativePosition(relativePos);
                    if (!Double.isNaN(testValue)) {
                        minIdeal = Math.min(minIdeal, testValue);
                        maxIdeal = Math.max(maxIdeal, testValue);
                    }
                }

                boolean hasIdealRange = minIdeal != Double.MAX_VALUE && maxIdeal != Double.MIN_VALUE && maxIdeal > minIdeal;
                boolean hasRppgRange = maxRppg > minRppg;
                if (sinBPDistortion != null && hasIdealRange && hasRppgRange) {
                    sinBPDistortion.updateScaledCurveRange(minRppg, maxRppg, minIdeal, maxIdeal);
                }
                
                // その拍の理想曲線を生成（1拍分のデータのみ）
                // 理想曲線のエントリーが不足している場合は追加
                while (idealCurveEntries.size() < entries.size()) {
                    idealCurveEntries.add(new Entry(idealCurveEntries.size(), Float.NaN));
                }
                
                int validCount = 0;
                for (int i = 0; i < beatSampleCount; i++) {
                    int entryIndex = beatStartIndex + i;
                    if (entryIndex >= 0 && entryIndex < idealCurveEntries.size() && entryIndex < entries.size()) {
                        // 位相オフセットを適用（遅延補正）
                        double relativePos = (double) i / Math.max(1, beatSampleCount - 1);
                        double adjustedRelativePos = relativePos + sinPhaseOffset;
                        // 0.0～1.0の範囲に正規化（周期境界を越えた場合の処理）
                        if (adjustedRelativePos < 0.0) {
                            adjustedRelativePos += 1.0;
                        } else if (adjustedRelativePos > 1.0) {
                            adjustedRelativePos -= 1.0;
                        }
                        double idealValue = sinBPDistortion.getIdealCurveValueByRelativePosition(adjustedRelativePos);
                        
                        if (!Double.isNaN(idealValue) && maxIdeal > minIdeal && maxRppg > minRppg) {
                            // 実測波形の範囲にスケーリング
                            idealValue = minRppg + (idealValue - minIdeal) * (maxRppg - minRppg) / (maxIdeal - minIdeal);
                            idealCurveEntries.get(entryIndex).setY((float) idealValue);
                            lastIdealValue = (float) idealValue;
                            lastIdealWaveform.add((float) idealValue);
                            validCount++;
                            
                            // デバッグログ（最初と最後の数点のみ）
                            if (i < 3 || i >= beatSampleCount - 3) {
                                Log.d("IdealCurve-Detail", String.format(Locale.getDefault(),
                                        "entryIndex=%d, relativePos=%.3f, idealValue=%.2f, scaled=%.2f",
                                        entryIndex, relativePos, idealValue, idealCurveEntries.get(entryIndex).getY()));
                            }
                        } else {
                            // 波形持続のため、既存値があれば維持し、なければ最後の理想値を利用
                            float currentValue = idealCurveEntries.get(entryIndex).getY();
                            if (Float.isNaN(currentValue) && !Float.isNaN(lastIdealValue)) {
                                idealCurveEntries.get(entryIndex).setY(lastIdealValue);
                                lastIdealWaveform.add(lastIdealValue);
                            } else {
                                idealCurveEntries.get(entryIndex).setY(currentValue);
                                if (!Float.isNaN(currentValue)) {
                                    lastIdealWaveform.add(currentValue);
                                }
                            }
                        }
                    }
                }
                
                Log.d("IdealCurve", String.format(Locale.getDefault(),
                        "Ideal curve updated: beatRange=[%d-%d], validEntries=%d/%d, rPPG=[%.2f-%.2f], ideal=[%.4f-%.4f], phaseOffset=%.4f",
                        beatStartIndex, beatEndIndex, validCount, beatSampleCount, minRppg, maxRppg, minIdeal, maxIdeal, sinPhaseOffset));
                
                // 理想曲線のデータセットを再設定する必要があることをマーク
                idealCurveNeedsRefresh = true;
            } else {
                Log.w("IdealCurve", String.format(Locale.getDefault(),
                        "Invalid beatSampleCount: %d, entries.size()=%d", beatSampleCount, entries.size()));
            }
            
            // 理想曲線の終了時刻を更新
            lastIdealEndTime = idealEndTime;
        }
        // 新しい拍が検出されていない場合は、既存の理想曲線データを保持（上書きしない）
        // これにより、理想曲線は1拍分のデータとして表示され、チャートがスクロールする際に一緒に流れる
    }

    // ===== リセット ／ 記録制御 =====
    public synchronized void reset() {
        stopPhaseLogging();
        notifyMeasurementLockReleasedIfNeeded();
        imuRecorder.stop();
        vibrationBurstController.stop();
        // 各 LogicProcessor 実装の reset() を呼び出す
        for (LogicProcessor lp : logicMap.values()) {
            if (lp instanceof Logic1)    ((Logic1)lp).reset();
            else if (lp instanceof Logic2)((Logic2)lp).reset();
        }

        // RealtimeBPの血圧値をリセット
        if (bpEstimator != null) {
            bpEstimator.reset();
        }

        // 記録データリストをクリア
        clearRecordedData(); // ★ 既存のクリアメソッドを呼び出す

        // UI を初期状態に更新
        updateUi(0, 0, 0, 0, 0, 0);
        isRecordingActive = false; // ★ リセット時に記録フラグもオフにする
        
        // 拍ごとのデータ範囲をリセット
        lastIdealEndTime = 0;
        lastIdealValue = Float.NaN;
        lastIdealWaveform.clear();
        lastIdealWaveformCursor = 0;
        sinPhaseOffset = DEFAULT_SIN_PHASE_OFFSET;  // 位相オフセットをデフォルト値にリセット
        resetOscillometricState();
    }

    synchronized boolean startRecording(TaskSelection task, Integer ackVersionCode,
                                        String launchId, long receivedAtMs) {
        recordingStartTime = System.currentTimeMillis();
        clearRecordedData();
        beatCounter = 0;
        resetOscillometricState();
        forcedPhaseCompletionNotified = false;
        imuRecorder.start();
        PhaseEventLogger recording = new PhaseEventLogger(sessionId, SystemClock.elapsedRealtime(),
                forcedPhaseTimelineEnabled && !forcedPhaseAutoStop,
                message -> Log.i(REALTIME_LOG_TAG, message));
        if (ackVersionCode != null
                && AutomationSession.ackWindowExpired(receivedAtMs, SystemClock.elapsedRealtime())) {
            imuRecorder.stop();
            return false;
        }

        phaseEvents = recording;
        isRecordingActive = true;
        if (ackVersionCode != null) {
            phaseEvents.launchAccepted(recordingStartTime, task, ackVersionCode, launchId);
        }
        setCurrentPhase(PHASE_PLACEMENT, recordingStartTime);
        phaseSnapshotTask = phaseSnapshotExecutor.scheduleAtFixedRate(
                () -> recording.snapshot(System.currentTimeMillis(), SystemClock.elapsedRealtime()),
                PhaseEventLogger.SNAPSHOT_INTERVAL_MS, PhaseEventLogger.SNAPSHOT_INTERVAL_MS,
                TimeUnit.MILLISECONDS);
        return true;
    }

    String recordingId() {
        PhaseEventLogger recording = phaseEvents;
        return recording == null ? null : recording.recordingId();
    }

    public synchronized void stopRecording() {
        isRecordingActive = false;
        stopPhaseLogging();
        finalizeCurrentPhase(System.currentTimeMillis());
        imuRecorder.stop();
    }

    private void stopPhaseLogging() {
        if (phaseEvents != null) {
            phaseEvents.stop();
            phaseEvents = null;
        }
        if (phaseSnapshotTask != null) {
            phaseSnapshotTask.cancel(false);
            phaseSnapshotTask = null;
        }
    }

    void close() {
        closed = true;
        stop();
        stopRecording();
        phaseSnapshotExecutor.shutdown();
        persistenceExecutor.shutdown();
    }

    synchronized boolean hasRecordedTrainingData() {
        return !recorded.recTrainingTs.isEmpty();
    }

    private void autosaveTrainingDataSnapshotIfNeeded() {
        if (!isRecordingActive) {
            return;
        }
        if (outputBaseName == null || outputBaseName.isEmpty()) {
            return;
        }
        if (beatCounter <= 0 || beatCounter % TRAINING_AUTOSAVE_EVERY_BEATS != 0) {
            return;
        }
        if (trainingAutosaveInFlight) {
            Log.d("GreenValueAnalyzer", "Training data autosave skipped because a previous autosave is still running");
            return;
        }
        String name = outputBaseName;
        String capturedSessionId = sessionId;
        int capturedBeat = beatCounter;
        RecordingData snapshot = recorded.copyTrainingData();
        RecordingData.ExportState state = snapshotExportState();
        trainingAutosaveInFlight = true;
        persistenceExecutor.execute(() -> {
            try {
                snapshot.saveTrainingDataToCsv(name, false, false, state);
                Log.i("GreenValueAnalyzer", "Training data autosaved at beat=" + capturedBeat
                        + " sessionId=" + capturedSessionId);
            } catch (Exception e) {
                Log.e("GreenValueAnalyzer", "Training data autosave failed", e);
            } finally {
                trainingAutosaveInFlight = false;
            }
        });
    }

    synchronized void persistRecording(String name, boolean isMode1, TaskSelection task,
                                       Runnable complete, Runnable finished) {
        // Stop drained the last frame. A new start or reset replaces the buffers.
        RecordingData stopped = recorded;
        RecordingData.ExportState state = snapshotExportState();
        RecordingPersistence.Metadata metadata;
        try {
            String json = buildSessionMetadata(name, task);
            metadata = () -> json;
        } catch (JSONException e) {
            metadata = () -> { throw new IOException("Could not build session metadata", e); };
        }
        RecordingPersistence.Metadata stoppedMetadata = metadata;
        String stoppedSessionId = sessionId;
        // Use the same writer for autosaves and final exports. A pending autosave must
        // never overwrite a final export, even when a legacy START reuses the basename.
        persistenceExecutor.execute(() -> {
            try {
                stopped.saveSession(name, isMode1, state, stoppedMetadata, complete);
            } catch (Exception e) {
                Log.e("RealtimeAutomation", "Session persistence failed sessionId=" + stoppedSessionId, e);
            } finally {
                ui.post(finished);
            }
        });
    }

    private RecordingData.ExportState snapshotExportState() {
        return new RecordingData.ExportState(currentPhase, imuRecorder.snapshotSamples(), currentISO,
                currentExposureTime, currentWhiteBalanceMode, currentFocusDistance,
                currentFNumber, currentAperture, currentSensorSensitivity, currentColorTemperature);
    }

    private RecordingData newRecordingData() {
        return new RecordingData(ctx,
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                message -> ui.post(() -> Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()),
                sessionId, subjectId, sessionNumber, activeMode, appVersion,
                coefficientVersion, recordingStartTime);
    }

    private void clearRecordedData() {
        recorded = newRecordingData();
        imuRecorder.clear();
        lastRecordedSinCurveEndTime = 0;
        lastBeatFrameIndex = 0;
        resetOscillometricState();
    }

    private void resetOscillometricState() {
        notifyMeasurementLockReleasedIfNeeded();
        vibrationBurstController.stop();
        greenBaselineInitialized = false;
        greenBaseline = 0.0;
        currentPhase = PHASE_PLACEMENT;
        currentPhaseStartMs = 0L;
        Arrays.fill(phaseStartTimesMs, -1L);
        Arrays.fill(phaseEndTimesMs, -1L);
        qualityGateStableStartMs = 0L;
        lastQualityPassedMs = 0L;
        pulseAmplitudeWindow.clear();
        lastQualityGatePassed = false;
        lastAmplitudeGatePassed = false;
        lastExposureGatePassed = false;
        lastPositionGatePassed = false;
        lastAreaGatePassed = false;
        phase2BaselineArea = 0.0;
        phase2TargetArea = 0.0;
        lastUiStateDispatchMs = 0L;
        synchronized (touchStateLock) {
            latestTouchSnapshot = new TouchFrameSnapshot(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, 0L);
        }
    }

    private void emitRealtimeBeatLog(long timestampMs, int beatIndex) {
        try {
            JSONObject root = new JSONObject();
            root.put("event", "bp_beat");
            root.put("session_id", sessionId);
            root.put("subject_id", subjectId);
            root.put("session_number", sessionNumber);
            root.put("mode", activeMode);
            root.put("beat_index", beatIndex);
            root.put("timestamp_ms", timestampMs);
            root.put("elapsed_time_s", recordingStartTime > 0 ? (timestampMs - recordingStartTime) / 1000.0 : 0.0);
            root.put("is_valid_beat", isDetectionValid());
            root.put("app_version", appVersion);
            root.put("coefficient_version", coefficientVersion);

            JSONObject camera = new JSONObject();
            camera.put("iso", currentISO);
            camera.put("exposure_time_ns", currentExposureTime);
            camera.put("white_balance_mode", currentWhiteBalanceMode);
            camera.put("focus_distance", currentFocusDistance);
            camera.put("f_number", currentFNumber);
            camera.put("aperture", currentAperture);
            camera.put("sensor_sensitivity", currentSensorSensitivity);
            camera.put("color_temperature", currentColorTemperature);
            camera.put("fps", DEFAULT_FPS);
            root.put("camera", camera);

            JSONObject rtbp = new JSONObject();
            rtbp.put("sbp", bpEstimator != null ? bpEstimator.getLastDisplayedSbp() : 0.0);
            rtbp.put("dbp", bpEstimator != null ? bpEstimator.getLastDisplayedDbp() : 0.0);
            rtbp.put("sbp_process", bpEstimator != null ? bpEstimator.getLastDisplayedSbp() : 0.0);
            rtbp.put("dbp_process", bpEstimator != null ? bpEstimator.getLastDisplayedDbp() : 0.0);
            rtbp.put("sbp_avg", bpEstimator != null ? bpEstimator.getLastDisplayedSbpAvg() : 0.0);
            rtbp.put("dbp_avg", bpEstimator != null ? bpEstimator.getLastDisplayedDbpAvg() : 0.0);
            rtbp.put("sbp_avg_process", bpEstimator != null ? bpEstimator.getLastDisplayedSbpAvg() : 0.0);
            rtbp.put("dbp_avg_process", bpEstimator != null ? bpEstimator.getLastDisplayedDbpAvg() : 0.0);
            rtbp.put("sbp_raw", bpEstimator != null ? bpEstimator.getLastRawSbp() : 0.0);
            rtbp.put("dbp_raw", bpEstimator != null ? bpEstimator.getLastRawDbp() : 0.0);
            rtbp.put("map_raw", bpEstimator != null ? bpEstimator.getLastMapRaw() : 0.0);
            rtbp.put("pp_raw", bpEstimator != null ? bpEstimator.getLastPpRaw() : 0.0);
            rtbp.put("map_smoothed", bpEstimator != null ? bpEstimator.getLastMapSmoothed() : 0.0);
            rtbp.put("pp_smoothed", bpEstimator != null ? bpEstimator.getLastPpSmoothed() : 0.0);
            rtbp.put("map_calibrated", bpEstimator != null ? bpEstimator.getLastMapCalibrated() : 0.0);
            rtbp.put("pp_calibrated", bpEstimator != null ? bpEstimator.getLastPpCalibrated() : 0.0);
            rtbp.put("postprocess_applied", bpEstimator != null ? bpEstimator.getLastPostprocessApplied() : 0);
            root.put("rtbp", rtbp);

            JSONObject sinD = new JSONObject();
            sinD.put("sbp", sinBPDistortion != null ? sinBPDistortion.getLastDisplayedSinSBP() : 0.0);
            sinD.put("dbp", sinBPDistortion != null ? sinBPDistortion.getLastDisplayedSinDBP() : 0.0);
            sinD.put("sbp_process", sinBPDistortion != null ? sinBPDistortion.getLastDisplayedSinSBP() : 0.0);
            sinD.put("dbp_process", sinBPDistortion != null ? sinBPDistortion.getLastDisplayedSinDBP() : 0.0);
            sinD.put("sbp_avg", sinBPDistortion != null ? sinBPDistortion.getLastDisplayedSinSBPAvg() : 0.0);
            sinD.put("dbp_avg", sinBPDistortion != null ? sinBPDistortion.getLastDisplayedSinDBPAvg() : 0.0);
            sinD.put("sbp_avg_process", sinBPDistortion != null ? sinBPDistortion.getLastDisplayedSinSBPAvg() : 0.0);
            sinD.put("dbp_avg_process", sinBPDistortion != null ? sinBPDistortion.getLastDisplayedSinDBPAvg() : 0.0);
            sinD.put("sbp_raw", sinBPDistortion != null ? sinBPDistortion.getCurrentRawSbp() : 0.0);
            sinD.put("dbp_raw", sinBPDistortion != null ? sinBPDistortion.getCurrentRawDbp() : 0.0);
            sinD.put("map_raw", sinBPDistortion != null ? sinBPDistortion.getLastMapRaw() : 0.0);
            sinD.put("pp_raw", sinBPDistortion != null ? sinBPDistortion.getLastPpRaw() : 0.0);
            sinD.put("map_smoothed", sinBPDistortion != null ? sinBPDistortion.getLastMapSmoothed() : 0.0);
            sinD.put("pp_smoothed", sinBPDistortion != null ? sinBPDistortion.getLastPpSmoothed() : 0.0);
            sinD.put("map_calibrated", sinBPDistortion != null ? sinBPDistortion.getLastMapCalibrated() : 0.0);
            sinD.put("pp_calibrated", sinBPDistortion != null ? sinBPDistortion.getLastPpCalibrated() : 0.0);
            sinD.put("postprocess_applied", sinBPDistortion != null ? sinBPDistortion.getLastPostprocessApplied() : 0);
            root.put("sinbp_d", sinD);

            JSONObject sinM = new JSONObject();
            sinM.put("sbp", sinBPModel != null ? sinBPModel.getLastDisplayedSinSBP() : 0.0);
            sinM.put("dbp", sinBPModel != null ? sinBPModel.getLastDisplayedSinDBP() : 0.0);
            sinM.put("sbp_process", sinBPModel != null ? sinBPModel.getLastDisplayedSinSBP() : 0.0);
            sinM.put("dbp_process", sinBPModel != null ? sinBPModel.getLastDisplayedSinDBP() : 0.0);
            sinM.put("sbp_avg", sinBPModel != null ? sinBPModel.getLastDisplayedSinSBPAvg() : 0.0);
            sinM.put("dbp_avg", sinBPModel != null ? sinBPModel.getLastDisplayedSinDBPAvg() : 0.0);
            sinM.put("sbp_avg_process", sinBPModel != null ? sinBPModel.getLastDisplayedSinSBPAvg() : 0.0);
            sinM.put("dbp_avg_process", sinBPModel != null ? sinBPModel.getLastDisplayedSinDBPAvg() : 0.0);
            sinM.put("sbp_raw", sinBPModel != null ? sinBPModel.getCurrentRawSbp() : 0.0);
            sinM.put("dbp_raw", sinBPModel != null ? sinBPModel.getCurrentRawDbp() : 0.0);
            sinM.put("map_raw", sinBPModel != null ? sinBPModel.getLastMapRaw() : 0.0);
            sinM.put("pp_raw", sinBPModel != null ? sinBPModel.getLastPpRaw() : 0.0);
            sinM.put("map_smoothed", sinBPModel != null ? sinBPModel.getLastMapSmoothed() : 0.0);
            sinM.put("pp_smoothed", sinBPModel != null ? sinBPModel.getLastPpSmoothed() : 0.0);
            sinM.put("map_calibrated", sinBPModel != null ? sinBPModel.getLastMapCalibrated() : 0.0);
            sinM.put("pp_calibrated", sinBPModel != null ? sinBPModel.getLastPpCalibrated() : 0.0);
            sinM.put("postprocess_applied", sinBPModel != null ? sinBPModel.getLastPostprocessApplied() : 0);
            root.put("sinbp_m", sinM);

            Log.i(REALTIME_LOG_TAG, root.toString());
        } catch (Exception e) {
            Log.e(REALTIME_LOG_TAG, "Failed to emit beat log", e);
        }
    }

    private void emitRealtimeVibrationStartLog(long timestampMs) {
        try {
            JSONObject root = new JSONObject();
            root.put("event", "vibration_start");
            root.put("session_id", sessionId);
            root.put("subject_id", subjectId);
            root.put("session_number", sessionNumber);
            root.put("mode", activeMode);
            root.put("phase", PHASE_REST);
            root.put("timestamp_ms", timestampMs);
            root.put("elapsed_time_s", recordingStartTime > 0
                    ? (timestampMs - recordingStartTime) / 1000.0
                    : 0.0);
            root.put("vib_state", vibrationBurstController.getVibState());
            Log.i(REALTIME_LOG_TAG, root.toString());
        } catch (Exception e) {
            Log.e(REALTIME_LOG_TAG, "Failed to emit vibration start log", e);
        }
    }

    // ===== CSV保存 =====
    public synchronized void saveIbiToCsv(String name) {

        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault());
        File downloadFolder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File csvFile = new File(downloadFolder, name + "_IBI_data.csv");

        // recorded.recIbi が空の場合はトースト表示して終了
        if (recorded.recIbi.isEmpty()) {
            ui.post(() ->
                    Toast.makeText(ctx, "記録された心拍間隔データがありません", Toast.LENGTH_SHORT).show()
            );
            return;
        }

        try (FileWriter writer = new FileWriter(csvFile)) {
            // ヘッダー行（SinBPDistortion値を追加）
            writer.append("IBI, bpmSD, Smoothed IBI, Smoothed BPM, SBP, DBP, SBP_Avg, DBP_Avg, SinSBP, SinDBP, SinSBP_Avg, SinDBP_Avg, Timestamp\n");

            // 記録データを CSV に書き出し
            double prevIbi = Double.NaN;
            for (int i = 0; i < recorded.recIbi.size(); i++) {
                double ibi = recorded.recIbi.get(i);
                // IBI が更新されていない場合は行を追加しない (このロジックは維持)
                if (!Double.isNaN(prevIbi) && Double.compare(ibi, prevIbi) == 0) {
                    // ただし、タイムスタンプが異なる場合は別のイベントとして記録するべきかもしれない。
                    // 現状はIBI値のみで判断している。
                    // もし、同じIBIでも連続して記録したい場合はこの continue を削除または条件変更。
                    continue;
                }
                prevIbi = ibi;

                String ts = sdf.format(new Date(recorded.recIbiTs.get(i))); // recorded.recIbiTs を使う
                writer
                        .append(String.format(Locale.getDefault(), "%.2f", recorded.recIbi.get(i))).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", recorded.recSd.get(i))).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", recorded.recSmIbi.get(i))).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", recorded.recSmBpm.get(i))).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", bpEstimator.getLastSbp())).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", bpEstimator.getLastDbp())).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", bpEstimator.getLastSbpAvg())).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", bpEstimator.getLastDbpAvg())).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", sinBPDistortion != null ? sinBPDistortion.getLastSinSBP() : 0.0)).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", sinBPDistortion != null ? sinBPDistortion.getLastSinDBP() : 0.0)).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", sinBPDistortion != null ? sinBPDistortion.getLastSinSBPAvg() : 0.0)).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", sinBPDistortion != null ? sinBPDistortion.getLastSinDBPAvg() : 0.0)).append(", ")
                        .append(ts)
                        .append("\n");
            }

            ui.post(() ->
                    Toast.makeText(ctx, "心拍間隔データ 保存完了", Toast.LENGTH_SHORT).show()
            );
        } catch (IOException e) {
            e.printStackTrace();
            ui.post(() ->
                    Toast.makeText(ctx, "心拍間隔データ 保存失敗", Toast.LENGTH_SHORT).show()
            );
        }
    }

    public synchronized void saveGreenValuesToCsv(String name) {
        // こちらも recValue が空の場合の処理を追加した方が親切
        if (recorded.recValue.isEmpty()) {
            ui.post(() ->
                    Toast.makeText(ctx, "記録された画像信号データがありません", Toast.LENGTH_SHORT).show()
            );
            return;
        }
        
        // Sin波データも含めたCSVを保存
        saveGreenValuesWithSinWaveToCsv(name);
    }
    
    private void saveGreenValuesWithSinWaveToCsv(String name) {
        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault());
        File downloadFolder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File csvFile = new File(downloadFolder, name + "_Green_with_SinWave.csv");

        try (FileWriter writer = new FileWriter(csvFile)) {
            // ヘッダー行
            writer.append("Green, SinWave, SinAmplitude, SinMean, SinIBI, Timestamp\n");

            // 記録データを CSV に書き出し
            for (int i = 0; i < recorded.recValue.size(); i++) {
                String ts = sdf.format(new Date(recorded.recValTs.get(i)));
                writer
                        .append(String.format(Locale.getDefault(), "%.2f", recorded.recValue.get(i))).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", 
                                i < recorded.recSinWave.size() ? recorded.recSinWave.get(i) : 0.0)).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", 
                                i < recorded.recSinAmplitude.size() ? recorded.recSinAmplitude.get(i) : 0.0)).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", 
                                i < recorded.recSinMean.size() ? recorded.recSinMean.get(i) : 0.0)).append(", ")
                        .append(String.format(Locale.getDefault(), "%.2f", 
                                i < recorded.recSinIBI.size() ? recorded.recSinIBI.get(i) : 0.0)).append(", ")
                        .append(ts)
                        .append("\n");
            }

            ui.post(() ->
                    Toast.makeText(ctx, "画像信号データ（Sin波含む）保存完了", Toast.LENGTH_SHORT).show()
            );
        } catch (IOException e) {
            e.printStackTrace();
            ui.post(() ->
                    Toast.makeText(ctx, "画像信号データ（Sin波含む）保存失敗", Toast.LENGTH_SHORT).show()
            );
        }
    }

    private void saveCsv(
            String n,
            List<String> head,
            List<Double> vals,
            List<Long> ts) {

        File dir = Environment
                .getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS);
        File f = new File(dir, n + ".csv");

        try (FileWriter w = new FileWriter(f)) {
            w.append(String.join(",", head)).append("\n");
            SimpleDateFormat sdf =
                    new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault());
            for (int i = 0; i < vals.size(); i++)
                w.append(String.format("%.2f", vals.get(i)))
                        .append(",")
                        .append(sdf.format(new Date(ts.get(i))))
                        .append("\n");
            ui.post(() -> Toast.makeText(ctx, "画像信号データ 保存完了",
                    Toast.LENGTH_SHORT).show());
        } catch (IOException e) {
            ui.post(() -> Toast.makeText(ctx, "画像信号データ 保存失敗",
                    Toast.LENGTH_SHORT).show());
        }
    }

    public synchronized double getLatestSmoothedBpm() {
        List<Double> smoothed = recorded.recSmBpm;
        int size = smoothed.size();
        return size == 0 ? 0.0 : smoothed.get(size - 1);
    }

    public synchronized void saveRawDataToCsv(String name, boolean isMode1) {
        recorded.saveRawDataToCsv(name, isMode1);
    }

    public synchronized void saveRTBPToCsv(String name, boolean isMode1) {
        recorded.saveRTBPToCsv(name, isMode1);
    }

    public synchronized void saveSinBPMToCsv(String name, boolean isMode1) {
        recorded.saveSinBPMToCsv(name, isMode1);
    }

    public synchronized void saveSinBPDToCsv(String name, boolean isMode1) {
        recorded.saveSinBPDToCsv(name, isMode1);
    }

    public synchronized void saveWaveDataToCsv(String name, boolean isMode1) {
        try {
            recorded.saveWaveDataToCsv(name, isMode1);
        } catch (IOException e) {
            Log.e("GreenValueAnalyzer", "WaveData export failed", e);
        }
    }

    public synchronized void saveImuDataToCsv(String name, boolean isMode1) {
        try {
            recorded.saveImuDataToCsv(name, isMode1, imuRecorder.snapshotSamples());
        } catch (IOException e) {
            Log.e("GreenValueAnalyzer", "ImuData export failed", e);
        }
    }

    public synchronized void saveTrainingDataToCsv(String name, boolean isMode1) {
        try {
            recorded.saveTrainingDataToCsv(name, isMode1, true, snapshotExportState());
        } catch (IOException e) {
            Log.e("GreenValueAnalyzer", "TrainingData export failed", e);
        }
    }

    private String buildSessionMetadata(String name, TaskSelection task) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("session_id", sessionId);
        root.put("subject_id", subjectId);
        root.put("session_number", sessionNumber);
        root.put("mode", activeMode);
        root.put("recording_start_time_ms", recordingStartTime);
        root.put("recording_end_time_ms", System.currentTimeMillis());
        root.put("completed", true);
        root.put("app_version", appVersion);
        root.put("coefficient_version", coefficientVersion);
        root.put(TaskSelection.TASK_TYPE, task.kind.type);
        root.put(TaskSelection.TASK_TEXT, task.taskText);
        root.put(TaskSelection.RECOVERY_TEXT, task.recoveryText);
        root.put(TaskSelection.REST_TEXT, task.restText);
        root.put("task_source", task.source);
        root.put("clock", passiveMapPpMode
                ? "camera_imageinfo_monotonic_ns"
                : "legacy_elapsed_realtime_compatible_monotonic_ns");

        JSONObject device = new JSONObject();
        device.put("manufacturer", Build.MANUFACTURER);
        device.put("model", Build.MODEL);
        device.put("device", Build.DEVICE);
        device.put("android_sdk", Build.VERSION.SDK_INT);
        root.put("device", device);

        JSONObject selftest = new JSONObject();
        selftest.put("forced", forcedPhaseTimelineEnabled);
        selftest.put("auto_stop", forcedPhaseAutoStop);
        selftest.put("placement_ms", getActivePlacementDurationMs());
        selftest.put("rest_ms", getActiveRestDurationMs());
        selftest.put("cold_ms", getActiveColdDurationMs());
        selftest.put("recovery_ms", getActiveRecoveryDurationMs());
        selftest.put("press_ms", getActiveColdDurationMs());
        selftest.put("release_ms", getActiveRecoveryDurationMs());
        root.put("selftest", selftest);

        JSONObject vibration = new JSONObject();
        vibration.put("enabled", true);
        vibration.put("mode", VibrationBurstController.MODE_CONTINUOUS);
        vibration.put("off_ms", 0);
        vibration.put("on_ms", VibrationBurstController.ON_MS);
        vibration.put("guard_ms", VibrationBurstController.GUARD_MS);
        vibration.put("amplitude", VibrationBurstController.AMPLITUDE_META);
        vibration.put("effect", vibrationBurstController.getEffectName());
        vibration.put("actuator_type_hint", vibrationBurstController.getActuatorTypeHint());
        vibration.put("active_phases", "rest,cold,recovery");
        vibration.put("commanded_frequency_hz", JSONObject.NULL);
        vibration.put("frequency_note", "API 34 createWaveform controls timing/amplitude, not actuator carrier frequency; estimate the observed carrier from IMU.");
        vibration.put("force_input_measured", false);
        root.put("vibration", vibration);

        JSONObject fingerPpg = new JSONObject();
        fingerPpg.put("enabled", passiveMapPpMode);
        fingerPpg.put("protocol", passiveMapPpMode
                ? "front_camera_fingertip_ppg_continuous_vibration"
                : "legacy_front_camera_finger_contact");
        fingerPpg.put("raw_signal", "fingertip_camera_ppg_only");
        fingerPpg.put("camera_lens", "front");
        fingerPpg.put("illumination", "screen");
        fingerPpg.put("chest_scg", "not_available_from_fingertip_only_capture");
        fingerPpg.put("clock", "camera_imageinfo_timestamp_ns");
        fingerPpg.put("camera_timestamp_source", cameraTimestampSource);
        fingerPpg.put("camera_timestamp_available", !"unavailable".equals(cameraTimestampSource));
        fingerPpg.put("camera_sensor_clock_comparable_to_imu", "realtime".equals(cameraTimestampSource));
        root.put("finger_ppg", fingerPpg);

        JSONObject imu = new JSONObject();
        imu.put("file", name + "_IMU_Data.csv");
        imu.put("role", passiveMapPpMode
                ? "active_phone_vibration_response_vse_plus_motion_quality_not_chest_scg"
                : "continuous_vibration_response_and_motion");
        imu.put("sample_rate_hint_hz", imuRecorder.getAccelerometerSampleRateHintHz());
        imu.put("accelerometer_observed_sample_rate_hint_hz", imuRecorder.getAccelerometerSampleRateHintHz());
        imu.put("gyroscope_observed_sample_rate_hint_hz", imuRecorder.getGyroscopeSampleRateHintHz());
        imu.put("sensors", "accel(m/s^2),gyro(rad/s)");
        imu.put("clock", "sensor_event_timestamp_ns");
        imu.put("cross_sensor_clock_note", "Use camera/IMU timing and PPG/VSE cross-features only when finger_ppg.camera_sensor_clock_comparable_to_imu is true.");
        imu.put("accelerometer_name", imuRecorder.getAccelerometerName());
        imu.put("accelerometer_vendor", imuRecorder.getAccelerometerVendor());
        imu.put("accelerometer_resolution_m_s2", imuRecorder.getAccelerometerResolution());
        imu.put("accelerometer_max_range_m_s2", imuRecorder.getAccelerometerMaximumRange());
        imu.put("accelerometer_min_delay_us", imuRecorder.getAccelerometerMinDelayUs());
        imu.put("gyroscope_name", imuRecorder.getGyroscopeName());
        imu.put("gyroscope_vendor", imuRecorder.getGyroscopeVendor());
        imu.put("gyroscope_resolution_rad_s", imuRecorder.getGyroscopeResolution());
        imu.put("gyroscope_max_range_rad_s", imuRecorder.getGyroscopeMaximumRange());
        imu.put("gyroscope_min_delay_us", imuRecorder.getGyroscopeMinDelayUs());
        root.put("imu", imu);

        JSONObject qualityGate = new JSONObject();
        qualityGate.put("passed", lastQualityGatePassed);
        qualityGate.put("amplitude_passed", lastAmplitudeGatePassed);
        qualityGate.put("exposure_passed", lastExposureGatePassed);
        qualityGate.put("position_passed", lastPositionGatePassed);
        qualityGate.put("area_passed", lastAreaGatePassed);
        qualityGate.put("stable_duration_ms", getActivePlacementDurationMs());
        qualityGate.put("ppg_amplitude_threshold", QUALITY_GATE_PPG_AMPLITUDE_THRESHOLD);
        qualityGate.put("min_y_threshold", QUALITY_GATE_MIN_Y_THRESHOLD);
        qualityGate.put("max_y_threshold", QUALITY_GATE_MAX_Y_THRESHOLD);
        qualityGate.put("amplitude_window_ms", QUALITY_GATE_AMPLITUDE_WINDOW_MS);
        qualityGate.put("grace_ms", QUALITY_GATE_GRACE_MS);
        qualityGate.put("contact_area_baseline_px2", CONTACT_AREA_BASELINE);
        qualityGate.put("contact_area_max_px2", CONTACT_AREA_MAX);
        qualityGate.put("contact_area_full_px2", CONTACT_AREA_FULL);
        qualityGate.put("contact_area_reference_density", REFERENCE_DENSITY);
        qualityGate.put("contact_area_device_density", deviceDensity);
        qualityGate.put("contact_area_percent_basis", "(normalized_in_zone_contact_area - baseline) / (full - baseline)");
        qualityGate.put("contact_area_basis", "in_zone_contact_area_normalized_to_pixel8_density");
        qualityGate.put("in_zone_sample_count", IN_ZONE_SAMPLE_COUNT);
        qualityGate.put("touch_target_tolerance_px", touchTargetTolerancePx);
        root.put("quality_gate", qualityGate);

        JSONObject colorRecording = new JSONObject();
        colorRecording.put("format", "YUV_420_888_roi_means");
        colorRecording.put("note", "中心ROIのYUV平均を保存し、端末ではBT.601 limited-rangeでR/G/B平均へ復元する。解析ではR/G/BとY/Cb/Crを候補として品質選択する。");
        colorRecording.put("pc_yuv_to_rgb_formula", "C=Y-16; D=U-128; E=V-128; R=clip((298*C+409*E+128)>>8); G=clip((298*C-100*D-208*E+128)>>8); B=clip((298*C+516*D+128)>>8)");
        colorRecording.put("roi_center_x_ratio", 0.5);
        colorRecording.put("roi_center_y_ratio", 0.5);
        colorRecording.put("roi_center_inset_ratio", ROI_CENTER_INSET_RATIO);
        colorRecording.put("roi_sample_stride", ROI_SAMPLE_STRIDE);
        colorRecording.put("columns", "Y_mean,U_mean,V_mean,R_mean,G_mean,B_mean");
        root.put("color_recording", colorRecording);
        root.put("green_raw", "raw BT.601 limited-range reconstructed G_mean from the center ROI, pre-Logic, no smoothing/normalization");

        JSONObject phases = new JSONObject();
        JSONObject placementPhase = new JSONObject();
        placementPhase.put("phase", PHASE_PLACEMENT);
        placementPhase.put("duration_ms", getActivePlacementDurationMs());
        placementPhase.put("duration_s", getActivePlacementDurationMs() / 1000.0);
        phases.put("placement", placementPhase);
        JSONObject restPhase = new JSONObject();
        restPhase.put("phase", PHASE_REST);
        restPhase.put("duration_ms", getActiveRestDurationMs());
        restPhase.put("duration_s", getActiveRestDurationMs() / 1000.0);
        phases.put("rest", restPhase);
        JSONObject coldPhase = new JSONObject();
        coldPhase.put("phase", PHASE_COLD);
        coldPhase.put("duration_ms", getActiveColdDurationMs());
        coldPhase.put("duration_s", getActiveColdDurationMs() / 1000.0);
        phases.put("cold", coldPhase);
        JSONObject recoveryPhase = new JSONObject();
        recoveryPhase.put("phase", PHASE_RECOVERY);
        recoveryPhase.put("duration_ms", getActiveRecoveryDurationMs());
        recoveryPhase.put("duration_s", getActiveRecoveryDurationMs() / 1000.0);
        phases.put("recovery", recoveryPhase);
        root.put("phases", phases);

        JSONArray phaseTimeline = new JSONArray();
        for (int phase = PHASE_PLACEMENT; phase <= PHASE_RECOVERY; phase++) {
            JSONObject phaseObject = new JSONObject();
            phaseObject.put("phase", phase);
            phaseObject.put("name", getPhaseName(phase));
            phaseObject.put("start_time_ms", phaseStartTimesMs[phase]);
            phaseObject.put("end_time_ms", phaseEndTimesMs[phase]);
            phaseTimeline.put(phaseObject);
        }
        // WHY: phasesはプロトコル構成として保存し、従来の開始/終了時刻配列は解析互換のため別キーで残す。
        root.put("phase_timeline", phaseTimeline);

        JSONObject geometry = new JSONObject();
        geometry.put("screen_width_px", screenWidthPx);
        geometry.put("screen_height_px", screenHeightPx);
        geometry.put("overlay_width_px", overlayWidthPx);
        geometry.put("overlay_height_px", overlayHeightPx);
        geometry.put("camera_hole_center_x_px", cameraHoleCenterX);
        geometry.put("camera_hole_center_y_px", cameraHoleCenterY);
        geometry.put("touch_target_center_x_px", touchTargetCenterX);
        geometry.put("touch_target_center_y_px", touchTargetCenterY);
        geometry.put("touch_target_top_y_px", touchTargetTopYPx);
        geometry.put("touch_target_half_width_px", touchTargetHalfWidthPx);
        geometry.put("touch_target_full_height_px", touchTargetHalfHeightPx);
        geometry.put("touch_target_shape", "bottom_half_ellipse");
        geometry.put("camera_to_touch_offset_px", cameraToTouchOffsetPx);
        root.put("geometry", geometry);
        return root.toString(2);
    }

    private String getPhaseName(int phase) {
        switch (phase) {
            case PHASE_PLACEMENT:
                return "placement";
            case PHASE_REST:
                return "rest";
            case PHASE_COLD:
                return "cold";
            case PHASE_RECOVERY:
                return "recovery";
            default:
                return "unknown";
        }
    }

    // ===== カメラ操作 =====
    public void stop() {
        camOpen = false;
        ProcessCameraProvider provider = cameraProvider;
        if (provider != null) {
            provider.unbindAll();
        }
        ImageAnalysis analysis = activeImageAnalysis;
        activeImageAnalysis = null;
        if (analysis != null) {
            analysis.clearAnalyzer();
        }
        ExecutorService executor = cameraProcessingExecutor;
        cameraProcessingExecutor = null;
        if (executor != null) {
            executor.shutdownNow();
        }
    }
    public void restartCamera()   { stop(); startCamera(); }

    public LogicProcessor getLogicProcessor(String key) {
        return logicMap.get(key);
    }

    private synchronized void applyCameraIso(int iso) {
        if (closed) {
            return;
        }
        updateISO(iso);
        ((BaseLogic) logicMap.get("Logic1")).updateISO(iso);
        ((BaseLogic) logicMap.get("Logic2")).updateISO(iso);
        sinBPDistortion.updateISO(iso);
        sinBPModel.updateISO(iso);
    }

    /**
     * ISO値を更新し、検出の有効/無効を制御
     */
    private void updateISO(int iso) {
        this.currentISO = iso;
        boolean shouldEnable = iso >= 300;
        
        if (isDetectionEnabled != shouldEnable) {
            isDetectionEnabled = shouldEnable;
            if (shouldEnable) {
                Log.d("GreenValueAnalyzer-ISO", "Detection enabled: ISO=" + iso);
            } else {
                Log.d("GreenValueAnalyzer-ISO", "Detection disabled: ISO=" + iso);
            }
        }
    }

    /**
     * 検出が有効かチェック
     */
    private boolean isDetectionValid() {
        if (passiveMapPpMode) {
            return lastAmplitudeGatePassed && lastExposureGatePassed;
        }
        return isDetectionEnabled && currentISO >= 300;
    }
}

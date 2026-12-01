// ─────────────────── MainActivity.java ───────────────────
package com.nakazawa.realtimeibibp;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputFilter;
import android.util.Log;
import android.util.DisplayMetrics;
import android.view.DisplayCutout;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends AppCompatActivity
        implements ModeSelectionFragment.OnModeSelectedListener {
    public static final String ACTION_START_AUTOMATED_SESSION =
            "com.nakazawa.realtimeibibp.action.START_AUTOMATED_SESSION";
    public static final String ACTION_STOP_AUTOMATED_SESSION =
            "com.nakazawa.realtimeibibp.action.STOP_AUTOMATED_SESSION";
    public static final String EXTRA_SESSION_ID = "session_id";
    public static final String EXTRA_SUBJECT_ID = "subject_id";
    public static final String EXTRA_SESSION_NUMBER = "session_number";
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_AUTOMATED = "automated";
    public static final String EXTRA_TEST_FORCE_PHASES = "test_force_phases";
    public static final String EXTRA_TEST_PLACEMENT_MS = "test_placement_ms";
    public static final String EXTRA_TEST_REST_MS = "test_rest_ms";
    public static final String EXTRA_TEST_PRESS_MS = "test_press_ms";
    public static final String EXTRA_TEST_RELEASE_MS = "test_release_ms";
    public static final String EXTRA_TEST_AUTO_STOP = "test_auto_stop";
    // Protocol lengths from the PC (ms, int). Missing or 0 keeps 2 min / 1 min / 2 min.
    public static final String EXTRA_REST_MS = "rest_ms";
    public static final String EXTRA_TASK_MS = "task_ms";
    public static final String EXTRA_RECOVERY_MS = "recovery_ms";
    // How long placement quality must hold (ms, int). Missing or 0 keeps 10 s.
    public static final String EXTRA_PLACEMENT_MS = "placement_ms";
    private static final String APP_VERSION = "1.0";
    private static final String COEFFICIENT_VERSION = "2026-04-10-smartphone-baseline-4session";
    private static final String AUTOMATION_LOG_TAG = "RealtimeAutomation";
    private static final String AUTOMATION_INTENT_CONSUMED = "automation_intent_consumed";
    private static final String TASK_PREFERENCES = "task_selection";
    private static final List<TaskSelection.Kind> MANUAL_TASKS = Arrays.asList(
            TaskSelection.Kind.HANDGRIP, TaskSelection.Kind.COLD_PRESSOR, TaskSelection.Kind.CUSTOM
    );
    private static final String MEASUREMENT_LOCK_TAG = "MeasurementLock";
    private static final float CUTOUT_FALLBACK_TOP_DP = 14f;
    private static final float STATUS_BAR_LANDING_MARGIN_DP = 2f;
    private static final float LANDING_ZONE_BOTTOM_PADDING_DP = 12f;
    private static final long IMU_LOW_RATE_WARNING_DELAY_MS = 3000L;
    private static final double IMU_LOW_RATE_WARNING_THRESHOLD_HZ = 250.0;

    // ===== 定数 =====
    private static final int REQUEST_WRITE_STORAGE = 112, CAMERA_PERMISSION_REQUEST_CODE = 101;
    static final int MODE_1 = 1, MODE_2 = 2, MODE_3 = 3, MODE_4 = 4, MODE_5 = 5,
            MODE_6 = 6, MODE_7 = 7, MODE_8 = 8, MODE_9 = 9, MODE_10 = 10;
    private static final int MODE_PASSIVE_MAP_PP = 11, REQ_BP = 201;

    // ===== UI =====
    private Button startButton, resetButton, modeBtn/*, bpMeasureButton*/;
    private Button testModeButton; // TEMP: テスト用 後で削除
    private EditText editTextName; private Spinner spinnerLogic;
    private Spinner taskTypeSpinner;
    private EditText taskTextInput, recoveryTextInput;
    private TextView recordingTimeRemaining;
    private TextView /*tvBPMax, tvBPMin,*/tvSBPRealtime,tvDBPRealtime, tvSBPAvg, tvDBPAvg;
    private TextView tvSinSBP, tvSinDBP, tvSinSBPAvg, tvSinDBPAvg; // SinBP(D)用
    private TextView tvSinSBPM, tvSinDBPM, tvSinSBPAvgM, tvSinDBPAvgM; // SinBP(M)用
    private TextView tvFNumber, tvISO, tvExposureTime, tvColorTemperature, tvWhiteBalance, tvFocusDistance, tvAperture, tvSensorSensitivity, tvFps;
    private TextView tvYmean, tvUmean, tvVmean, tvContactArea, tvTouchPressure, tvTouchCenter, tvTouchAxis, tvTouchValid, tvPhaseInfo, tvPressTarget, tvImuHz, tvGreenInfo, tvImuVib;
    private FrameLayout touchCaptureOverlay;
    private ScrollView mainScrollView;
    private View landingZoneView, illuminationRingView, signalQualityIndicator, cameraHoleMarker, statusBarTouchBlocker;
    private TextView tvPhaseStatus, tvQualityStatus, tvTargetProgressLabel, tvCurrentProgressLabel;
    private TextView landingZoneLabel, landingInstructionLabel;
    private ProgressBar pressTargetBar, pressCurrentBar;

    private CaptureViewModel capture;
    private GreenValueAnalyzer analyzer;
    private final OnBackPressedCallback manualCaptureBack = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            // A manual capture owns the camera until the timer or protocol stops it.
        }
    };
    private long imuWarningPhaseStartMs = -1L;
    private boolean imuLowRateWarningShown;
    private boolean measurementLockActive = false;
    private float lastTouchX = 0f;
    private float lastTouchY = 0f;
    private float lastTouchMajor = 0f;
    private float lastTouchMinor = 0f;
    private float lastTouchPressure = 0f;
    
    // ===== 画面輝度制御 =====
    private void setMaxBrightness() {
        WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
        layoutParams.screenBrightness = 1.0f; // 最大輝度（0.0-1.0）
        getWindow().setAttributes(layoutParams);
    }

    // ===== onCreate =====
    @Override protected void onCreate(Bundle s){
        long receivedAtMs = SystemClock.elapsedRealtime();
        super.onCreate(s);
        capture = new ViewModelProvider(this).get(CaptureViewModel.class);
        analyzer = capture.analyzer;
        configureEdgeToEdgeWindow();
        setContentView(R.layout.activity_main);
        
        // 画面の輝度を最大に設定
        setMaxBrightness();
        
        requestCameraPermission();
        initUi();
        capture.attach(this);
        getOnBackPressedDispatcher().addCallback(this, manualCaptureBack);
        attachAnalyzerViews();
        bindRealtimeBpViews();
        bindSinBpDistortionViews();
        bindSinBpModelViews();
        // Camera X API 色温度関連情報のコールバックを設定
        analyzer.setCameraInfoCallback((fNumber, iso, exposureTime, colorTemperature, whiteBalanceMode, focusDistance, aperture, sensorSensitivity, awbGainText, fps) -> {
            runOnUiThread(() -> {
                tvFNumber.setText(String.format(Locale.getDefault(), "F-Number: %s", formatFloatOrMissing(fNumber, "%.1f")));
                tvISO.setText(String.format(Locale.getDefault(), "ISO: %s", formatIntOrMissing(iso)));
                tvExposureTime.setText(String.format(Locale.getDefault(), "Exposure(ns): %s", formatLongOrMissing(exposureTime)));
                tvColorTemperature.setText(String.format(Locale.getDefault(), "AWB R/B gain: %s", awbGainText));
                tvWhiteBalance.setText(String.format(Locale.getDefault(), "WB Mode: %s", formatIntOrMissing(whiteBalanceMode)));
                tvFocusDistance.setText(String.format(Locale.getDefault(), "Focus: %s", formatFloatOrMissing(focusDistance, "%.2f")));
                tvAperture.setText(String.format(Locale.getDefault(), "Aperture: %s", formatFloatOrMissing(aperture, "%.1f")));
                tvSensorSensitivity.setText(String.format(Locale.getDefault(), "Sensor sensitivity: %s", formatFloatOrMissing(sensorSensitivity, "%.0f")));
                tvFps.setText(String.format(Locale.getDefault(), "FPS: %.1f", fps));
                
            });
        });
        
        spinnerLogic.setSelection("Logic2".equals(analyzer.getActiveLogic()) ? 1 : 0);
        setMode(capture.mode);
        renderTestMode();
        renderModeValues();
        refreshCaptureControls();

        // Android can restore the original launch Intent even after setIntent().
        boolean firstDelivery = !capture.initialIntentConsumed
                && (s == null || !s.getBoolean(AUTOMATION_INTENT_CONSUMED));
        capture.initialIntentConsumed = true;
        consumeAutomationIntent(getIntent(), receivedAtMs, firstDelivery);
    }

    private void configureEdgeToEdgeWindow() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(ContextCompat.getColor(this, R.color.green_color));
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(true);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams layoutParams = getWindow().getAttributes();
            layoutParams.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(layoutParams);
        }
    }

    void startMeasurementLockIfNeeded() {
        if (measurementLockActive) {
            return;
        }
        try {
            startLockTask();
            measurementLockActive = true;
        } catch (Exception e) {
            Log.w(MEASUREMENT_LOCK_TAG, "startLockTask failed", e);
        }
        applyMeasurementImmersiveMode();
    }

    private void applyMeasurementImmersiveMode() {
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller == null) {
            return;
        }
        // WHY: アプリ起動直後から通知/ナビ領域の誤操作を抑える。
        controller.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        controller.hide(WindowInsetsCompat.Type.systemBars());
    }

    // ===== UI初期化 =====
    private void initUi() {
        modeBtn = findViewById(R.id.show_mode_select_fragment_button);
        startButton = findViewById(R.id.start_button);
        resetButton = findViewById(R.id.reset_button);
        testModeButton = findViewById(R.id.test_mode_button); // TEMP: テスト用 後で削除
        editTextName = findViewById(R.id.editTextName);
        spinnerLogic = findViewById(R.id.spinnerLogicSelection);
//        bpMeasureButton = findViewById(R.id.btn_bp_measure);
//        tvBPMax = findViewById(R.id.tvBPMax);
//        tvBPMin = findViewById(R.id.tvBPMin);
        
        // Camera X API 色温度関連情報のTextViewを初期化
        tvFNumber = findViewById(R.id.tvFNumber);
        tvISO = findViewById(R.id.tvISO);
        tvExposureTime = findViewById(R.id.tvExposureTime);
        tvColorTemperature = findViewById(R.id.tvColorTemperature);
        tvWhiteBalance = findViewById(R.id.tvWhiteBalance);
        tvFocusDistance = findViewById(R.id.tvFocusDistance);
        tvAperture = findViewById(R.id.tvAperture);
        tvSensorSensitivity = findViewById(R.id.tvSensorSensitivity);
        tvFps = findViewById(R.id.tvFps);
        tvYmean = findViewById(R.id.tvYmean);
        tvUmean = findViewById(R.id.tvUmean);
        tvVmean = findViewById(R.id.tvVmean);
        tvContactArea = findViewById(R.id.tvContactArea);
        tvTouchPressure = findViewById(R.id.tvTouchPressure);
        tvTouchCenter = findViewById(R.id.tvTouchCenter);
        tvTouchAxis = findViewById(R.id.tvTouchAxis);
        tvTouchValid = findViewById(R.id.tvTouchValid);
        tvPhaseInfo = findViewById(R.id.tvPhaseInfo);
        tvPressTarget = findViewById(R.id.tvPressTarget);
        tvImuHz = findViewById(R.id.tvImuHz);
        tvGreenInfo = findViewById(R.id.tvGreenInfo);
        tvImuVib = findViewById(R.id.tvImuVib);
        mainScrollView = findViewById(R.id.mainScrollView);
        touchCaptureOverlay = findViewById(R.id.touchCaptureOverlay);
        statusBarTouchBlocker = findViewById(R.id.statusBarTouchBlocker);
        landingZoneView = findViewById(R.id.landingZoneView);
        illuminationRingView = findViewById(R.id.illuminationRingView);
        signalQualityIndicator = findViewById(R.id.signalQualityIndicator);
        cameraHoleMarker = findViewById(R.id.cameraHoleMarker);
        landingZoneLabel = findViewById(R.id.landingZoneLabel);
        landingInstructionLabel = findViewById(R.id.landingInstructionLabel);
        tvPhaseStatus = findViewById(R.id.tvPhaseStatus);
        tvQualityStatus = findViewById(R.id.tvQualityStatus);
        tvTargetProgressLabel = findViewById(R.id.tvTargetProgressLabel);
        tvCurrentProgressLabel = findViewById(R.id.tvCurrentProgressLabel);
        pressTargetBar = findViewById(R.id.pressTargetBar);
        pressCurrentBar = findViewById(R.id.pressCurrentBar);

        String[] logics = {"Logic1","Logic2"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this,
                R.layout.spinner_item,               // 選択中アイテム用
                logics
        );
        adapter.setDropDownViewResource(
                R.layout.spinner_dropdown_item       // ドロップダウンリスト用
        );
        spinnerLogic.setAdapter(adapter);

        spinnerLogic.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (capture.recording) {
                    int pinnedPosition = "Logic2".equals(analyzer.getActiveLogic()) ? 1 : 0;
                    if (position != pinnedPosition) {
                        spinnerLogic.setSelection(pinnedPosition);
                    }
                } else {
                    analyzer.setActiveLogic(parent.getItemAtPosition(position).toString());
                }
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                if (!capture.recording) {
                    analyzer.setActiveLogic("Logic1");
                }
            }
        });

        /*bpLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                r -> {
                    if (r.getResultCode() == Activity.RESULT_OK && r.getData() != null) {
                        Intent d = r.getData();
                        updateBPRange(d.getDoubleExtra("BP_MAX", 0),
                                d.getDoubleExtra("BP_MIN", 0));
                        analyzer.restartCamera();
                    }
                });*/

        modeBtn.setOnClickListener(v -> {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.mode_select_fragment_container,
                            new ModeSelectionFragment())
                    .commit();
            FrameLayout container = findViewById(R.id.mode_select_fragment_container);
            container.setVisibility(View.VISIBLE);
            container.bringToFront();
            container.requestLayout();
            v.setVisibility(View.GONE);
        });

        initTaskSelectionUi();
        startButton.setOnClickListener(v -> startRecording());

        resetButton.setOnClickListener(v -> {
            if (capture.recording || capture.isSaving()) {
                return;
            }
            analyzer.reset();
            capture.protocolCompleted = false;
            // 血圧表示もクリア
            tvSBPRealtime.setText("SBP : 0.0");
            tvDBPRealtime.setText("DBP : 0.0");
            tvSBPAvg.setText("SBP(Average) : 0.0");
            tvDBPAvg.setText("DBP(Average) : 0.0");
            tvPhaseStatus.setText("指でカメラを軽く覆ってください（押さない）");
            tvQualityStatus.setText("品質ゲート待機中");
            pressTargetBar.setProgress(0);
            pressCurrentBar.setProgress(0);
        });
        testModeButton.setOnClickListener(v -> toggleTestMode()); // TEMP: テスト用 後で削除
        initOscillometricGuidanceUi();
        /*bpMeasureButton.setOnClickListener(v ->
                bpLauncher.launch(new Intent(this, PressureAnalyze.class))
        );*/
    }

    private void initTaskSelectionUi() {
        taskTypeSpinner = findViewById(R.id.task_type);
        taskTextInput = findViewById(R.id.task_text);
        recoveryTextInput = findViewById(R.id.recovery_text);
        recordingTimeRemaining = findViewById(R.id.recording_time_remaining);

        List<String> labels = new ArrayList<>();
        for (TaskSelection.Kind kind : MANUAL_TASKS) {
            labels.add(getString(kind.label));
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, R.layout.spinner_item, labels);
        adapter.setDropDownViewResource(R.layout.spinner_dropdown_item);
        taskTypeSpinner.setAdapter(adapter);

        InputFilter taskTextFilter = (source, start, end, dest, dstart, dend) -> {
            String candidate = dest.subSequence(0, dstart).toString()
                    + source.subSequence(start, end) + dest.subSequence(dend, dest.length());
            return candidate.isEmpty() || TaskSelection.isValidText(candidate)
                    ? null : dest.subSequence(dstart, dend);
        };
        taskTextInput.setFilters(new InputFilter[] {taskTextFilter});
        recoveryTextInput.setFilters(new InputFilter[] {taskTextFilter});
        taskTypeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                int visibility = MANUAL_TASKS.get(position) == TaskSelection.Kind.CUSTOM
                        ? View.VISIBLE : View.GONE;
                taskTextInput.setVisibility(visibility);
                recoveryTextInput.setVisibility(visibility);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        SharedPreferences preferences = getSharedPreferences(TASK_PREFERENCES, MODE_PRIVATE);
        TaskSelection.Kind saved = TaskSelection.Kind.selectable(
                preferences.getString(TaskSelection.TASK_TYPE, TaskSelection.Kind.COLD_PRESSOR.type));
        taskTypeSpinner.setSelection(MANUAL_TASKS.indexOf(
                saved == null ? TaskSelection.Kind.COLD_PRESSOR : saved));
        if (saved == TaskSelection.Kind.CUSTOM) {
            taskTextInput.setText(preferences.getString(TaskSelection.TASK_TEXT, ""));
            recoveryTextInput.setText(preferences.getString(TaskSelection.RECOVERY_TEXT, ""));
        }
    }

    private void attachAnalyzerViews() {
        analyzer.attachViews(
                findViewById(R.id.lineChart),
                findViewById(R.id.greenValueTextView),
                findViewById(R.id.ibiTextView),
                findViewById(R.id.BPMSD),
                findViewById(R.id.HRTextView),
                findViewById(R.id.SmoothedIbiTextView),
                findViewById(R.id.SmoothedHRTextView));
        analyzer.setDeviceDensity(getResources().getDisplayMetrics().density);
        analyzer.setOscillometricUiCallback(this::renderOscillometricUiState);
    }

    private void initOscillometricGuidanceUi() {
        applyIlluminationGuideColor(Color.parseColor("#2EE6A6"));
        pressTargetBar.setMax(1000);
        pressCurrentBar.setMax(1000);
        pressTargetBar.setProgress(0);
        pressCurrentBar.setProgress(0);
        // WHY: 寒冷昇圧プロトコルでは押し込み誘導を出さず、記録列だけ互換性のため残す。
        tvTargetProgressLabel.setVisibility(View.GONE);
        tvCurrentProgressLabel.setVisibility(View.GONE);
        pressTargetBar.setVisibility(View.GONE);
        pressCurrentBar.setVisibility(View.GONE);
        tvPressTarget.setVisibility(View.GONE);
        tvPhaseStatus.setText("指でカメラを軽く覆ってください（押さない）");
        tvQualityStatus.setText("品質ゲート待機中");

        touchCaptureOverlay.setClickable(false);
        touchCaptureOverlay.setFocusable(false);
        statusBarTouchBlocker.setOnTouchListener((v, event) -> true);
        touchCaptureOverlay.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                positionLandingZoneFromCutout());
        touchCaptureOverlay.setOnApplyWindowInsetsListener((v, insets) -> {
            applySystemBarInsets(insets);
            positionLandingZoneFromCutout();
            return insets;
        });
        touchCaptureOverlay.requestApplyInsets();
        touchCaptureOverlay.post(this::positionLandingZoneFromCutout);
    }

    private void positionLandingZoneFromCutout() {
        if (touchCaptureOverlay == null || landingZoneView == null || illuminationRingView == null
                || cameraHoleMarker == null || statusBarTouchBlocker == null || touchCaptureOverlay.getWidth() <= 0) {
            return;
        }

        WindowInsets insets = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                ? touchCaptureOverlay.getRootWindowInsets()
                : null;
        Rect cutoutRect = getFrontCameraCutoutRect(insets);
        int[] overlayLocation = new int[2];
        touchCaptureOverlay.getLocationOnScreen(overlayLocation);

        float holeCenterX = touchCaptureOverlay.getWidth() / 2f;
        float holeCenterY = dpToPx(CUTOUT_FALLBACK_TOP_DP);
        if (cutoutRect != null) {
            holeCenterX = cutoutRect.centerX() - overlayLocation[0];
            holeCenterY = cutoutRect.centerY() - overlayLocation[1];
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && insets != null && insets.getDisplayCutout() != null) {
            holeCenterY = insets.getDisplayCutout().getSafeInsetTop() - overlayLocation[1];
        }

        holeCenterX = clamp(holeCenterX, cameraHoleMarker.getWidth() / 2f,
                touchCaptureOverlay.getWidth() - cameraHoleMarker.getWidth() / 2f);
        int statusTopInset = insets != null ? getStatusTopInset(insets) : statusBarTouchBlocker.getHeight();
        float minTouchableTop = statusTopInset + dpToPx(STATUS_BAR_LANDING_MARGIN_DP);
        float maxTouchableTop = Math.max(minTouchableTop,
                touchCaptureOverlay.getHeight() - landingZoneView.getHeight() - dpToPx(LANDING_ZONE_BOTTOM_PADDING_DP));
        float targetTop = clamp(minTouchableTop, minTouchableTop, maxTouchableTop);
        float targetCenterX = clamp(holeCenterX, landingZoneView.getWidth() / 2f,
                touchCaptureOverlay.getWidth() - landingZoneView.getWidth() / 2f);

        // WHY: ステータスバー内はOSがtouchを握り接触面積を読めないため、計測ゾーンは必ずバー直下のtouch感知域に置く。
        // WHY: 横位置はパンチホールに追従し、指先でカメラを覆いながら指の腹が下側ゾーンへ自然に乗る配置にする。
        placeChild(cameraHoleMarker, holeCenterX - cameraHoleMarker.getWidth() / 2f,
                Math.max(0f, holeCenterY - cameraHoleMarker.getHeight() / 2f));
        placeChild(landingZoneView, targetCenterX - landingZoneView.getWidth() / 2f, targetTop);
        placeChild(illuminationRingView, targetCenterX - illuminationRingView.getWidth() / 2f,
                targetTop);
        placeChild(landingZoneLabel, targetCenterX - landingZoneLabel.getWidth() / 2f,
                targetTop + (landingZoneView.getHeight() - landingZoneLabel.getHeight()) / 2f);
        placeChild(landingInstructionLabel, targetCenterX - landingInstructionLabel.getWidth() / 2f,
                targetTop + landingZoneView.getHeight() + dpToPx(6f));

        updateTouchTargetGeometry();
    }

    private void applySystemBarInsets(WindowInsets insets) {
        if (insets == null) {
            return;
        }
        int statusTopInset = getStatusTopInset(insets);
        int navigationBottomInset = getNavigationBottomInset(insets);

        if (statusBarTouchBlocker != null) {
            ViewGroup.LayoutParams params = statusBarTouchBlocker.getLayoutParams();
            if (params != null && params.height != statusTopInset) {
                params.height = statusTopInset;
                statusBarTouchBlocker.setLayoutParams(params);
            }
        }
        if (mainScrollView != null) {
            // WHY: edge-to-edge時に最下部の情報パネルがジェスチャーバーの下へ潜らないよう、システム領域分だけ余白を足す。
            mainScrollView.setPadding(
                    mainScrollView.getPaddingLeft(),
                    mainScrollView.getPaddingTop(),
                    mainScrollView.getPaddingRight(),
                    navigationBottomInset);
        }
    }

    private int getStatusTopInset(WindowInsets insets) {
        int topInset = insets.getSystemWindowInsetTop();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && insets.getDisplayCutout() != null) {
            topInset = Math.max(topInset, insets.getDisplayCutout().getSafeInsetTop());
        }
        return topInset;
    }

    private int getNavigationBottomInset(WindowInsets insets) {
        return insets.getSystemWindowInsetBottom();
    }

    private Rect getFrontCameraCutoutRect(WindowInsets insets) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || insets == null || insets.getDisplayCutout() == null) {
            return null;
        }
        DisplayCutout cutout = insets.getDisplayCutout();
        Rect bestRect = null;
        int displayCenterX = getResources().getDisplayMetrics().widthPixels / 2;
        for (Rect rect : cutout.getBoundingRects()) {
            if (rect == null || rect.isEmpty()) {
                continue;
            }
            if (bestRect == null
                    || Math.abs(rect.centerX() - displayCenterX) < Math.abs(bestRect.centerX() - displayCenterX)) {
                bestRect = rect;
            }
        }
        return bestRect;
    }

    private void placeChild(View child, float left, float top) {
        if (child == null) {
            return;
        }
        child.setX(left);
        child.setY(top);
    }

    private float dpToPx(float dp) {
        return dp * getResources().getDisplayMetrics().density;
    }

    private float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private void updateTouchTargetGeometry() {
        if (analyzer == null || touchCaptureOverlay == null || landingZoneView == null || cameraHoleMarker == null) {
            return;
        }
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        float cameraHoleCenterX = cameraHoleMarker.getX() + cameraHoleMarker.getWidth() / 2f;
        float cameraHoleCenterY = cameraHoleMarker.getY() + cameraHoleMarker.getHeight() / 2f;
        int[] overlayLocation = new int[2];
        int[] landingZoneLocation = new int[2];
        touchCaptureOverlay.getLocationOnScreen(overlayLocation);
        landingZoneView.getLocationOnScreen(landingZoneLocation);
        // WHY: タッチ座標は raw 座標から overlay 原点を引いているため、ゾーン楕円も同じ画面座標基準から変換する。
        float touchTargetCenterX = landingZoneLocation[0] - overlayLocation[0] + landingZoneView.getWidth() / 2f;
        float touchTargetTopY = landingZoneLocation[1] - overlayLocation[1];
        float touchTargetHalfWidth = landingZoneView.getWidth() / 2f;
        float touchTargetFullHeight = landingZoneView.getHeight();
        analyzer.setTouchTargetGeometry(
                metrics.widthPixels,
                metrics.heightPixels,
                touchCaptureOverlay.getWidth(),
                touchCaptureOverlay.getHeight(),
                cameraHoleCenterX,
                cameraHoleCenterY,
                touchTargetCenterX,
                touchTargetTopY,
                touchTargetHalfWidth,
                touchTargetFullHeight,
                (touchTargetTopY + touchTargetFullHeight / 2f) - cameraHoleCenterY);
    }

    private boolean handleTouchOverlayEvent(MotionEvent event) {
        if (analyzer == null || event == null) {
            return false;
        }
        if (isTouchInsideStatusBarBlocker(event)) {
            // WHY: 緑帯はキャプチャ対象外なので、通知シェード誤操作を抑えつつ接触計測にも混ぜない。
            return false;
        }
        int pointerIndex = event.getActionIndex();
        if (pointerIndex < 0 || pointerIndex >= event.getPointerCount()) {
            pointerIndex = 0;
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                int activePointerCount = event.getPointerCount();
                boolean pointerUp = event.getActionMasked() == MotionEvent.ACTION_POINTER_UP;
                int measurementCount = pointerUp ? Math.max(0, activePointerCount - 1) : activePointerCount;
                float[] touchXs = new float[measurementCount];
                float[] touchYs = new float[measurementCount];
                float[] touchMajors = new float[measurementCount];
                float[] touchMinors = new float[measurementCount];
                float[] touchSizes = new float[measurementCount];
                float[] touchPressures = new float[measurementCount];
                if (touchCaptureOverlay != null) {
                    int[] overlayLocation = new int[2];
                    touchCaptureOverlay.getLocationOnScreen(overlayLocation);
                    int outIndex = 0;
                    for (int i = 0; i < activePointerCount; i++) {
                        if (pointerUp && i == pointerIndex) {
                            continue;
                        }
                        // WHY: オーバレイを全画面化したため、どの子Viewがタッチ対象でも同じ座標系で接触面積を記録する。
                        touchXs[outIndex] = event.getRawX(i) - overlayLocation[0];
                        touchYs[outIndex] = event.getRawY(i) - overlayLocation[1];
                        touchMajors[outIndex] = event.getTouchMajor(i);
                        touchMinors[outIndex] = event.getTouchMinor(i);
                        touchSizes[outIndex] = event.getSize(i);
                        touchPressures[outIndex] = event.getPressure(i);
                        outIndex++;
                    }
                } else {
                    int outIndex = 0;
                    for (int i = 0; i < activePointerCount; i++) {
                        if (pointerUp && i == pointerIndex) {
                            continue;
                        }
                        touchXs[outIndex] = event.getX(i);
                        touchYs[outIndex] = event.getY(i);
                        touchMajors[outIndex] = event.getTouchMajor(i);
                        touchMinors[outIndex] = event.getTouchMinor(i);
                        touchSizes[outIndex] = event.getSize(i);
                        touchPressures[outIndex] = event.getPressure(i);
                        outIndex++;
                    }
                }
                if (measurementCount > 0) {
                    int representativeIndex = Math.min(pointerIndex, measurementCount - 1);
                    lastTouchX = touchXs[representativeIndex];
                    lastTouchY = touchYs[representativeIndex];
                    lastTouchMajor = touchMajors[representativeIndex];
                    lastTouchMinor = touchMinors[representativeIndex];
                    lastTouchPressure = touchPressures[representativeIndex];
                }
                analyzer.updateTouchMeasurements(
                        touchXs,
                        touchYs,
                        touchMajors,
                        touchMinors,
                        touchSizes,
                        touchPressures,
                        measurementCount,
                        true,
                        event.getEventTime());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                analyzer.updateTouchMeasurements(
                        lastTouchX,
                        lastTouchY,
                        lastTouchMajor,
                        lastTouchMinor,
                        event.getSize(pointerIndex),
                        lastTouchPressure,
                        false,
                        event.getEventTime());
                return true;
            default:
                return false;
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (isTouchInsideStatusBarBlocker(event)) {
            return true;
        }
        handleTouchOverlayEvent(event);
        return super.dispatchTouchEvent(event);
    }

    private boolean isTouchInsideStatusBarBlocker(MotionEvent event) {
        if (statusBarTouchBlocker == null || statusBarTouchBlocker.getHeight() <= 0) {
            return false;
        }
        int pointerIndex = event.getActionIndex();
        if (pointerIndex < 0 || pointerIndex >= event.getPointerCount()) {
            pointerIndex = 0;
        }
        int[] blockerLocation = new int[2];
        statusBarTouchBlocker.getLocationOnScreen(blockerLocation);
        float rawX = event.getRawX(pointerIndex);
        float rawY = event.getRawY(pointerIndex);
        return rawX >= blockerLocation[0]
                && rawX <= blockerLocation[0] + statusBarTouchBlocker.getWidth()
                && rawY >= blockerLocation[1]
                && rawY <= blockerLocation[1] + statusBarTouchBlocker.getHeight();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return super.onTouchEvent(event);
    }

    private void renderOscillometricUiState(GreenValueAnalyzer.OscillometricUiState state) {
        runOnUiThread(() -> {
            tvPhaseStatus.setText(formatPhaseInstruction(state));
            tvQualityStatus.setText(formatQualityText(state));
            signalQualityIndicator.setBackgroundTintList(ColorStateList.valueOf(
                    state.qualityPassed ? Color.parseColor("#2EE6A6") : Color.parseColor("#FF7A7A")));
            pressTargetBar.setProgress((int) Math.round(state.pressTarget * 1000.0));
            pressCurrentBar.setProgress((int) Math.round(state.currentPressProgress * 1000.0));
            tvYmean.setText(String.format(Locale.getDefault(), "Y_mean: %.2f", state.yMean));
            tvUmean.setText(String.format(Locale.getDefault(), "U_mean: %.2f", state.uMean));
            tvVmean.setText(String.format(Locale.getDefault(), "V_mean: %.2f", state.vMean));
            // WHY: 1行が長いとSensor Infoの列が崩れるため、P8換算in-zoneとrawを改行で短く分ける。
            tvContactArea.setText(String.format(Locale.getDefault(),
                    "contact_area(P8 px^2)\n  in-zone: %.0f (基準16000/100%%=18000)\n  raw: %.0f px^2",
                    state.inZoneContactArea,
                    state.rawContactArea));
            tvTouchPressure.setText(String.format(Locale.getDefault(), "touch_pressure: %.3f", state.touchPressure));
            tvTouchCenter.setText(String.format(Locale.getDefault(), "touch_cx/cy: %.1f, %.1f", state.touchCx, state.touchCy));
            tvTouchAxis.setText(String.format(Locale.getDefault(), "touch_major/minor: %.1f, %.1f", state.touchMajor, state.touchMinor));
            tvTouchValid.setText(String.format(Locale.getDefault(), "touch_valid: %d", state.touchValid ? 1 : 0));
            tvPhaseInfo.setText(String.format(Locale.getDefault(), "phase: %s (%d)", getPhaseName(state.phase), state.phase));
            tvImuHz.setText(String.format(Locale.getDefault(), "IMU: %.0f Hz", state.imuHz));
            tvGreenInfo.setText(String.format(Locale.getDefault(), "green/dcGreen: %.2f / %.2f", state.greenValue, state.dcGreenValue));
            tvImuVib.setText(String.format(Locale.getDefault(), "IMU振動: %.3f", state.imuVibRms));
            maybeShowImuLowRateWarning(state);
        });
    }

    private void maybeShowImuLowRateWarning(GreenValueAnalyzer.OscillometricUiState state) {
        long nowMs = System.currentTimeMillis();
        if (state.phase < 1) {
            imuWarningPhaseStartMs = -1L;
            imuLowRateWarningShown = false;
            return;
        }
        if (imuWarningPhaseStartMs < 0L) {
            imuWarningPhaseStartMs = nowMs;
        }
        // WHY: Android 12+ではマイクアクセスOFF時にIMUが200Hzへ制限され、VFE確認を実機中に見逃しやすい。
        if (!imuLowRateWarningShown
                && nowMs - imuWarningPhaseStartMs >= IMU_LOW_RATE_WARNING_DELAY_MS
                && state.imuHz > 0.0
                && state.imuHz < IMU_LOW_RATE_WARNING_THRESHOLD_HZ) {
            imuLowRateWarningShown = true;
            Toast.makeText(this, "IMUレート低下: マイクアクセスONと高サンプリング権限を確認", Toast.LENGTH_LONG).show();
        }
    }

    private String formatFloatOrMissing(float value, String pattern) {
        if (value < 0f || Float.isNaN(value)) {
            return "--";
        }
        return String.format(Locale.getDefault(), pattern, value);
    }

    private String formatIntOrMissing(int value) {
        return value < 0 ? "--" : String.format(Locale.getDefault(), "%d", value);
    }

    private String formatLongOrMissing(long value) {
        return value < 0L ? "--" : String.format(Locale.getDefault(), "%d", value);
    }

    private String getPhaseName(int phase) {
        switch (phase) {
            case 0:
                return "placement";
            case 1:
                return "rest";
            case 2:
                return "cold";
            case 3:
                return "recovery";
            default:
                return "unknown";
        }
    }

    private String formatPhaseInstruction(GreenValueAnalyzer.OscillometricUiState state) {
        boolean legacy = capture.task.kind == TaskSelection.Kind.LEGACY;
        if (capture.protocolCompleted && !legacy && !capture.testModeActive) {
            return getString(R.string.phase_complete);
        }
        String remaining = formatRemainingText(state);
        switch (state.phase) {
            case 0:
                return (legacy ? "指でカメラを軽く覆ってください（押さない）"
                        : getString(R.string.phase_placement)) + "\n" + remaining;
            case 1:
                return legacy ? "安静にしてください（" + remaining + "）"
                        : capture.task.restText + "\n" + remaining;
            case 2:
                return capture.task.taskText + "\n" + remaining;
            case 3:
                return legacy ? capture.task.recoveryText + "（" + remaining + "）"
                        : capture.task.recoveryText + "\n" + remaining;
            default:
                return "指でカメラを軽く覆ってください（押さない）";
        }
    }

    private String formatRemainingText(GreenValueAnalyzer.OscillometricUiState state) {
        if (state.phase == 0) {
            return "品質OKを保ってください（あと" + Math.max(1L, (long) Math.ceil(state.phaseRemainingMs / 1000.0)) + "秒キープ）";
        }
        return "あと" + Math.max(0L, (long) Math.ceil(state.phaseRemainingMs / 1000.0)) + "秒";
    }

    private String formatQualityText(GreenValueAnalyzer.OscillometricUiState state) {
        return String.format(
                Locale.getDefault(),
                "A:%s Exp:%s Pos:%s Touch:%s 面積:%s\n%s",
                formatAmplitudeLabel(state),
                state.exposureStatus,
                formatPositionLabel(state),
                formatTouchLabel(state),
                state.areaStatus,
                formatQualityReasonSummary(state));
    }

    private String formatAmplitudeLabel(GreenValueAnalyzer.OscillometricUiState state) {
        return state.amplitudePassed ? "OK" : "弱い";
    }

    private String formatPositionLabel(GreenValueAnalyzer.OscillometricUiState state) {
        return state.positionPassed ? "OK" : "ずれ";
    }

    private String formatTouchLabel(GreenValueAnalyzer.OscillometricUiState state) {
        return state.touchValid ? "ON" : "OFF";
    }

    private String formatQualityReasonSummary(GreenValueAnalyzer.OscillometricUiState state) {
        if (state.qualityPassed) {
            return "品質OK";
        }
        List<String> reasons = new ArrayList<>();
        if (!state.amplitudePassed) {
            reasons.add("振幅弱い");
        }
        if (!state.exposurePassed) {
            reasons.add(state.exposureStatus);
        }
        if (!state.positionPassed) {
            reasons.add("位置ずれ");
        }
        if (!state.touchValid) {
            reasons.add("Touch OFF");
        }
        if (!state.areaPassed) {
            reasons.add("面積" + state.areaStatus);
        }
        return "NG理由: " + joinReasons(reasons);
    }

    private String joinReasons(List<String> reasons) {
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < reasons.size(); i++) {
            if (i > 0) {
                joined.append("・");
            }
            joined.append(reasons.get(i));
        }
        return joined.toString();
    }

    private String formatQualityHint(GreenValueAnalyzer.OscillometricUiState state) {
        if (!state.touchValid) {
            return "下の枠に指の腹を置いてください";
        }
        if (!state.positionPassed) {
            return "下の枠の中心に合わせてください";
        }
        if (!state.areaPassed) {
            return "大きすぎ".equals(state.areaStatus) ? "接触を少し弱めてください" : "もう少し覆ってください";
        }
        if (!state.exposurePassed) {
            return "明るすぎ(指浮き)".equals(state.exposureStatus)
                    ? "カメラに指の腹を乗せてください"
                    : "明るさが安定するよう覆ってください";
        }
        if (!state.amplitudePassed) {
            return "指を動かさず脈波を待ってください";
        }
        return "そのまま保持";
    }

    private void applyIlluminationGuideColor(int color) {
        // 将来の画面駆動マルチ波長はこの1箇所から切り替える。
        illuminationRingView.setBackgroundTintList(ColorStateList.valueOf(color));
        landingZoneView.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#2EE6A6")));
    }

    private void toggleTestMode() { // TEMP: テスト用 後で削除
        capture.testModeActive = !capture.testModeActive;
        analyzer.setTestModeActive(capture.testModeActive);
        renderTestMode();
        Toast.makeText(this, capture.testModeActive ? "TEST: 録画なしでphase確認" : "TEST終了", Toast.LENGTH_SHORT).show();
    }

    private void renderTestMode() {
        testModeButton.setText(capture.testModeActive ? "TEST ON" : "TEST"); // TEMP: テスト用 後で削除
        testModeButton.setTextColor(capture.testModeActive ? Color.parseColor("#101F1C") : Color.parseColor("#78CCCC")); // TEMP: テスト用 後で削除
        testModeButton.setBackgroundTintList(ColorStateList.valueOf(capture.testModeActive ? Color.parseColor("#2EE6A6") : Color.TRANSPARENT)); // TEMP: テスト用 後で削除
    } // TEMP: テスト用 後で削除

    // ===== カメラ許可 =====
    private void requestCameraPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                ContextCompat.checkSelfPermission(this,
                        android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {

            if (!shouldShowRequestPermissionRationale(
                    android.Manifest.permission.CAMERA)) {
                showPermissionSettingsDialog();
            } else {
                new AlertDialog.Builder(this)
                        .setTitle("カメラの許可が必要です")
                        .setMessage("カメラのパーミッションを許可してください")
                        .setPositiveButton("OK",
                                (d, w) ->
                                        requestPermissions(
                                                new String[]{android.Manifest.permission.CAMERA},
                                                CAMERA_PERMISSION_REQUEST_CODE))
                        .setCancelable(false).show();
            }
        }
    }

    private void bindRealtimeBpViews() {
        tvSBPRealtime = findViewById(R.id.tvSBPRealtime);
        tvDBPRealtime = findViewById(R.id.tvDBPRealtime);
        tvSBPAvg      = findViewById(R.id.tvSBPAvg);
        tvDBPAvg      = findViewById(R.id.tvDBPAvg);
    }

    void renderRealtimeBp(double sbp, double dbp, double sbpAvg, double dbpAvg) {
        tvSBPRealtime.setText(String.format(Locale.getDefault(),
                "SBP : %.1f", sbp));
        tvDBPRealtime.setText(String.format(Locale.getDefault(),
                "DBP : %.1f", dbp));
        tvSBPAvg.setText(String.format(Locale.getDefault(),
                "SBP(Average) : %.1f", sbpAvg));
        tvDBPAvg.setText(String.format(Locale.getDefault(),
                "DBP(Average) : %.1f", dbpAvg));
    }

    private void bindSinBpDistortionViews() {
        tvSinSBP = findViewById(R.id.tvSinSBP);
        tvSinDBP = findViewById(R.id.tvSinDBP);
        tvSinSBPAvg = findViewById(R.id.tvSinSBPAvg);
        tvSinDBPAvg = findViewById(R.id.tvSinDBPAvg);
    }

    void renderSinBpDistortion(double sinSbp, double sinDbp, double sinSbpAvg, double sinDbpAvg) {
        tvSinSBP.setText(String.format(Locale.getDefault(),
                "SinSBP(D) : %.1f", sinSbp));
        tvSinDBP.setText(String.format(Locale.getDefault(),
                "SinDBP(D) : %.1f", sinDbp));
        tvSinSBPAvg.setText(String.format(Locale.getDefault(),
                "SinSBP(D)(Avg) : %.1f", sinSbpAvg));
        tvSinDBPAvg.setText(String.format(Locale.getDefault(),
                "SinDBP(D)(Avg) : %.1f", sinDbpAvg));
    }

    private void bindSinBpModelViews() {
        tvSinSBPM = findViewById(R.id.tvSinSBPM);
        tvSinDBPM = findViewById(R.id.tvSinDBPM);
        tvSinSBPAvgM = findViewById(R.id.tvSinSBPAvgM);
        tvSinDBPAvgM = findViewById(R.id.tvSinDBPAvgM);
    }

    void renderSinBpModel(double sinSbp, double sinDbp, double sinSbpAvg, double sinDbpAvg) {
        tvSinSBPM.setText(String.format(Locale.getDefault(),
                "SinSBP(M) : %.1f", sinSbp));
        tvSinDBPM.setText(String.format(Locale.getDefault(),
                "SinDBP(M) : %.1f", sinDbp));
        tvSinSBPAvgM.setText(String.format(Locale.getDefault(),
                "SinSBP(M)(Avg) : %.1f", sinSbpAvg));
        tvSinDBPAvgM.setText(String.format(Locale.getDefault(),
                "SinDBP(M)(Avg) : %.1f", sinDbpAvg));
    }

    private void showPermissionSettingsDialog() {
        new AlertDialog.Builder(this)
                .setTitle("カメラの許可が要求されています")
                .setMessage("カメラの許可が要求されています")
                .setPositiveButton("Open Settings", (d, w) -> {
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    i.setData(Uri.fromParts("package", getPackageName(), null));
                    startActivity(i);
                })
                .setNegativeButton("Cancel",
                        (d, w) ->
                                Toast.makeText(this, "Camera permission is required.",
                                        Toast.LENGTH_SHORT).show())
                .setCancelable(false).show();
    }

    @Override public void onRequestPermissionsResult(
            int code, @NonNull String[] p, @NonNull int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == CAMERA_PERMISSION_REQUEST_CODE) {
            if (r.length == 0 || r[0] != PackageManager.PERMISSION_GRANTED) {
                showPermissionSettingsDialog();
            } else {
                // onStart already tried to bind before the grant and left camOpen set,
                // so startCamera() alone would return without binding.
                analyzer.restartCamera();
            }
        }
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        // アプリが再開されたときに輝度を最大に設定
        setMaxBrightness();
        startMeasurementLockIfNeeded();
    }

    @Override
    protected void onStart() {
        super.onStart();
        capture.setCameraVisible(true);
    }

    @Override
    protected void onStop() {
        if (!isChangingConfigurations() || !capture.recording) {
            capture.setCameraVisible(false);
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        capture.detach(this);
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(AUTOMATION_INTENT_CONSUMED, true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        long receivedAtMs = SystemClock.elapsedRealtime();
        super.onNewIntent(intent);
        consumeAutomationIntent(intent, receivedAtMs, true);
    }

    private void consumeAutomationIntent(Intent intent, long receivedAtMs, boolean firstDelivery) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_START_AUTOMATED_SESSION.equals(action) || ACTION_STOP_AUTOMATED_SESSION.equals(action)) {
            setIntent(new Intent(intent).setAction(null));
            if (firstDelivery) {
                handleAutomationIntent(intent, receivedAtMs);
            }
        } else {
            setIntent(intent);
        }
    }

    // ===== onActivityResult =====
//    @Override protected void onActivityResult(int req, int res, Intent data) {
//        super.onActivityResult(req, res, data);
//        if (req == REQUEST_WRITE_STORAGE &&
//                !Environment.isExternalStorageManager())
//            Toast.makeText(this, "Permission denied.",
//                    Toast.LENGTH_SHORT).show();
//
//        if (req == REQ_BP && res == Activity.RESULT_OK && data != null) {
//            updateBPRange(data.getDoubleExtra("BP_MAX", 0),
//                    data.getDoubleExtra("BP_MIN", 0));
//            analyzer.startCamera();
//        }
//    }


    // ===== BP表示更新 =====
    /*private void updateBPRange(double max, double min) {
        runOnUiThread(() -> {
            tvBPMax.setText(String.format(Locale.getDefault(),
                    "BP Max : %.1f", max));
            tvBPMin.setText(String.format(Locale.getDefault(),
                    "BP Min : %.1f", min));
        });
    }*/


    private void setMode(int m) {
        runOnUiThread(() ->
                ((TextView) findViewById(R.id.tvMode)).setText("mode : " + m));
    }

    // ===== Recording / Training =====
    private void startRecording() {
        if (capture.recording || capture.isSaving()) {
            return;
        }
        TaskSelection.Kind kind = MANUAL_TASKS.get(taskTypeSpinner.getSelectedItemPosition());
        String taskText = taskTextInput.getText().toString();
        String recoveryText = recoveryTextInput.getText().toString();
        TaskSelection task = TaskSelection.forApp(kind, taskText, recoveryText, this::getString);
        if (task == null) {
            EditText invalidInput = TaskSelection.isValidText(taskText) ? recoveryTextInput : taskTextInput;
            invalidInput.requestFocus();
            invalidInput.setError(getString(R.string.task_text_error, TaskSelection.MAX_CHARS));
            return;
        }
        getSharedPreferences(TASK_PREFERENCES, MODE_PRIVATE).edit()
                .putString(TaskSelection.TASK_TYPE, task.kind.type)
                .putString(TaskSelection.TASK_TEXT, task.taskText)
                .putString(TaskSelection.RECOVERY_TEXT, task.recoveryText)
                .apply();
        if (capture.testModeActive) {
            toggleTestMode();
        }
        String subject = editTextName.getText().toString().trim();
        String baseName = buildManualBaseName(subject);
        synchronized (analyzer) {
            prepareSession(baseName, subject, 0, capture.mode);
            analyzer.configureForcedPhaseTimeline(false, true, 0L, 0L, 0L, 0L);
            analyzer.configureProtocolDurations(0L, 0L, 0L);  // manual recordings keep the built-in lengths
            analyzer.configurePlacementDuration(0L);
            analyzer.startRecording(task, null, null, 0L);
            capture.beginRecording(baseName, capture.mode, false, task);
        }
        renderModeValues();
        showPhaseInstructions();
        // mode-1または初期状態（mode = -1）の場合は1分、それ以外は5分
        int recordingMinutes = (capture.mode == MODE_1 || capture.mode == -1) ? 1 : 5;
        String message = recordingMinutes + "分間の記録を開始しました";
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        capture.startManualTimer(recordingMinutes * 60_000L);
        refreshCaptureControls();
    }

    void refreshCaptureControls() {
        boolean manual = capture.recording && !capture.automated;
        manualCaptureBack.setEnabled(manual);
        modeBtn.setEnabled(!manual);
        testModeButton.setEnabled(!manual);
        spinnerLogic.setEnabled(!capture.recording);
        recordingTimeRemaining.setVisibility(manual ? View.VISIBLE : View.GONE);
        if (manual) {
            recordingTimeRemaining.setText(getString(R.string.recording_time_remaining,
                    (capture.manualMillisRemaining + 999) / 1000));
        }
        if (capture.protocolCompleted && capture.task.kind != TaskSelection.Kind.LEGACY) {
            tvPhaseStatus.setText(R.string.phase_complete);
        }
    }

    private void showPhaseInstructions() {
        View focused = getCurrentFocus();
        if (focused != null) {
            InputMethodManager input = getSystemService(InputMethodManager.class);
            if (input != null && focused.getWindowToken() != null) {
                input.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            }
            focused.clearFocus();
        }
        mainScrollView.post(() -> mainScrollView.scrollTo(0, 0));
    }

    private void handleAutomationIntent(Intent intent, long receivedAtMs) {
        String action = intent.getAction();
        String rawSessionId = intent.getStringExtra(EXTRA_SESSION_ID);
        Bundle extras = intent.getExtras();
        Log.i(AUTOMATION_LOG_TAG, "handleAutomationIntent action=" + action + " sessionId=" + rawSessionId);
        if (ACTION_STOP_AUTOMATED_SESSION.equals(action)) {
            Object matchSession = extras != null && extras.containsKey(TaskSelection.MATCH_SESSION)
                    ? extras.get(TaskSelection.MATCH_SESSION) : false;
            Object recordingId = extras == null ? null : extras.get(AutomationSession.RECORDING_ID);
            if (AutomationSession.shouldStop(matchSession, capture.recording, capture.sessionId,
                    analyzer.recordingId(), rawSessionId, recordingId)) {
                capture.stopAndPersist();
            }
            return;
        }

        String sessionId = AutomationSession.normalizeSessionId(rawSessionId, System.currentTimeMillis());
        Map<String, Object> launchExtras = new HashMap<>();
        if (extras != null) {
            for (String key : new String[] {TaskSelection.TASK_TYPE, TaskSelection.TASK_TEXT_B64,
                    TaskSelection.RECOVERY_TEXT_B64, TaskSelection.REST_TEXT_B64,
                    TaskSelection.REQUIRE_IDLE, AutomationSession.LAUNCH_ID}) {
                if (extras.containsKey(key)) {
                    launchExtras.put(key, extras.get(key));
                }
            }
        }
        boolean hasLaunchId = launchExtras.containsKey(AutomationSession.LAUNCH_ID);
        Object launchExtra = launchExtras.get(AutomationSession.LAUNCH_ID);
        String launchId = launchExtra instanceof String ? (String) launchExtra : null;
        Integer ackVersionCode = launchExtras.isEmpty() ? null : appVersionCode();
        if (AutomationSession.hasInvalidManagedSessionId(hasLaunchId, launchExtra, rawSessionId, sessionId)) {
            logLaunchRejected(rawSessionId, launchId, "invalid_extras", ackVersionCode);
            return;
        }
        TaskSelection.LaunchDecision launch = TaskSelection.evaluateLaunch(
                launchExtras, capture.recording || capture.isSaving(), this::getString);
        if (launch.reason != null) {
            logLaunchRejected(sessionId, launchId, launch.reason, ackVersionCode);
            return;
        }

        synchronized (analyzer) {
            AutomationSession.StartAction start = AutomationSession.startAction(ackVersionCode != null,
                    Boolean.TRUE.equals(launchExtras.get(TaskSelection.REQUIRE_IDLE)),
                    capture.recording, capture.isSaving(), receivedAtMs, SystemClock.elapsedRealtime());
            if (start == AutomationSession.StartAction.REJECT_BUSY) {
                logLaunchRejected(sessionId, launchId, "busy", ackVersionCode);
                return;
            }
            if (start == AutomationSession.StartAction.REPLACE) {
                capture.stopAndPersist();
            }
            startAutomatedSession(intent, sessionId, launch.selection, ackVersionCode, launchId, receivedAtMs);
        }
    }

    private void logLaunchRejected(String sessionId, String launchId, String reason, int versionCode) {
        Log.i("RealtimeSession", PhaseEventLogger.launchRejected(
                sessionId, System.currentTimeMillis(), reason, versionCode, launchId));
    }

    private int appVersionCode() {
        try {
            return (int) getPackageManager()
                    .getPackageInfo(getPackageName(), PackageManager.PackageInfoFlags.of(0))
                    .getLongVersionCode();
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private void startAutomatedSession(Intent intent, String sessionId, TaskSelection task,
                                       Integer ackVersionCode, String launchId, long receivedAtMs) {
        String subject = intent.getStringExtra(EXTRA_SUBJECT_ID);
        if (subject == null || subject.trim().isEmpty()) {
            subject = sessionId;
        }
        int requestedMode = intent.getIntExtra(EXTRA_MODE, MODE_PASSIVE_MAP_PP);
        boolean testForcePhases = intent.getBooleanExtra(EXTRA_TEST_FORCE_PHASES, false);
        Log.i(AUTOMATION_LOG_TAG, "startAutomatedSession sessionId=" + sessionId
                + " mode=" + requestedMode + " test_force_phases=" + testForcePhases);
        prepareSession(sessionId, subject.trim(), intent.getIntExtra(EXTRA_SESSION_NUMBER, 0), requestedMode);
        analyzer.configureForcedPhaseTimeline(
                testForcePhases,
                intent.getBooleanExtra(EXTRA_TEST_AUTO_STOP, true),
                intent.getIntExtra(EXTRA_TEST_PLACEMENT_MS, 0),
                intent.getIntExtra(EXTRA_TEST_REST_MS, 0),
                intent.getIntExtra(EXTRA_TEST_PRESS_MS, 0),
                intent.getIntExtra(EXTRA_TEST_RELEASE_MS, 0));
        analyzer.configurePlacementDuration(intent.getIntExtra(EXTRA_PLACEMENT_MS, 0));
        analyzer.configureProtocolDurations(
                intent.getIntExtra(EXTRA_REST_MS, 0),
                intent.getIntExtra(EXTRA_TASK_MS, 0),
                intent.getIntExtra(EXTRA_RECOVERY_MS, 0));
        if (!analyzer.startRecording(task, ackVersionCode, launchId, receivedAtMs)) {
            logLaunchRejected(sessionId, launchId, "busy", ackVersionCode);
            return;
        }
        capture.beginRecording(sessionId, requestedMode, true, task);
        capture.mode = requestedMode;
        setMode(requestedMode);
        editTextName.setText(subject.trim());
        renderModeValues();
        refreshCaptureControls();
        if (ackVersionCode != null) {
            showPhaseInstructions();
        }
        Toast.makeText(this, "自動計測を開始しました: " + sessionId, Toast.LENGTH_SHORT).show();
    }

    private void prepareSession(String baseName, String subjectId, int sessionNumber, int selectedMode) {
        analyzer.configureSession(baseName, subjectId, sessionNumber, selectedMode,
                APP_VERSION, COEFFICIENT_VERSION, baseName);
        analyzer.setPassiveMapPpMode(selectedMode == MODE_PASSIVE_MAP_PP);
        Object logic = spinnerLogic.getSelectedItem();
        if (logic != null) {
            analyzer.setActiveLogic(logic.toString());
        }
    }

    private void renderModeValues() {
        if (capture.mode == MODE_PASSIVE_MAP_PP && (capture.recording || !capture.sessionId.isEmpty())) {
            tvSBPRealtime.setText("SBP : 解析後");
            tvDBPRealtime.setText("DBP : 解析後");
            tvSBPAvg.setText("SBP(Average) : 解析後");
            tvDBPAvg.setText("DBP(Average) : 解析後");
            tvPhaseStatus.setText("前面カメラを指先で軽く覆ってください（押し込み不要・計測中は連続振動）");
        }
    }

    private String buildManualBaseName(String subject) {
        // A path separator in the typed name would point the files outside Download/.
        String base = (subject == null || subject.isEmpty()) ? "session" : subject.replaceAll("[/\\\\]", "_");
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        return base + "_m" + capture.mode + "_" + ts;
    }

    // ===== Mode選択コールバック =====
    @Override
    public void onModeSelected(int m) {
        // ── 既に再生中なら停止 ──
        capture.stopStimuli();

        // ── モード切替処理 ──
        capture.mode = m;
        setMode(m);
        Toast.makeText(this, "Selected Mode: " + m, Toast.LENGTH_SHORT).show();

        // ── モードに応じて即再生開始 ──
        if (capture.mode == MODE_3) {                                  // bass  +10%
            capture.midiHapticPlayer = new MidiHaptic(getApplication(), analyzer, null, +0.10);
            capture.midiHapticPlayer.start();

        } else if (capture.mode == MODE_4) {                           // bass  -10%
            capture.midiHapticPlayer = new MidiHaptic(getApplication(), analyzer, null, -0.10);
            capture.midiHapticPlayer.start();

        } else if (capture.mode == MODE_5) {                           // musica +10%
            Uri u = Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.musica);
            capture.midiHapticPlayer = new MidiHaptic(getApplication(), analyzer, u, +1.20);
            capture.midiHapticPlayer.start();

        } else if (capture.mode == MODE_6) {                           // musicb +10%
            Uri u = Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.musicb);
            capture.midiHapticPlayer = new MidiHaptic(getApplication(), analyzer, u, +1.20);
            capture.midiHapticPlayer.start();

        } else if (capture.mode == MODE_7) {                           // musicc -10%
            Uri u = Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.musicc);
            capture.midiHapticPlayer = new MidiHaptic(getApplication(), analyzer, u, -0.10);
            capture.midiHapticPlayer.start();

        } else if (capture.mode == MODE_8) {                           // musicd -10%
            Uri u = Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.musicd);
            capture.midiHapticPlayer = new MidiHaptic(getApplication(), analyzer, u, -0.10);
            capture.midiHapticPlayer.start();

        } else if (capture.mode == MODE_9) {                           // 交感神経優位モード（強化学習）
            capture.initReinforcementLearning();
            Toast.makeText(this, "交感神経優位モード（強化学習）を開始しました", Toast.LENGTH_SHORT).show();

        } else if (capture.mode == MODE_10) {                          // 副交感神経優位モード（強化学習）
            capture.initReinforcementLearning();
            Toast.makeText(this, "副交感神経優位モード（強化学習）を開始しました", Toast.LENGTH_SHORT).show();

        } else if (capture.mode == MODE_2) {                           // ランダム刺激
            capture.startRandomStimuli();
            Toast.makeText(this, "ランダム刺激モードを開始しました", Toast.LENGTH_SHORT).show();
        }
    }

    // ===== 戻るボタン処理 =====
    @Override public void onBackPressed() {
        if (capture.recording && !capture.automated) {
            return;
        }
        Fragment f = getSupportFragmentManager()
                .findFragmentById(R.id.mode_select_fragment_container);
        if (f instanceof ModeSelectionFragment) {
            getSupportFragmentManager().beginTransaction().remove(f).commit();
            findViewById(R.id.mode_select_fragment_container)
                    .setVisibility(View.GONE);
            modeBtn.setVisibility(View.VISIBLE);
        } else super.onBackPressed();
    }


    // ===== CSV保存 =====
    public void saveRawDataToCsv() {
        String name = capture.sessionId.isEmpty() ? buildManualBaseName(editTextName.getText().toString().trim()) : capture.sessionId;
        analyzer.saveRawDataToCsv(name, capture.mode == MODE_1 || capture.mode == -1);
    }
    public void saveRTBPToCsv() {
        String name = capture.sessionId.isEmpty() ? buildManualBaseName(editTextName.getText().toString().trim()) : capture.sessionId;
        analyzer.saveRTBPToCsv(name, capture.mode == MODE_1 || capture.mode == -1);
    }
    public void saveSinBPMToCsv() {
        String name = capture.sessionId.isEmpty() ? buildManualBaseName(editTextName.getText().toString().trim()) : capture.sessionId;
        analyzer.saveSinBPMToCsv(name, capture.mode == MODE_1 || capture.mode == -1);
    }
    public void saveSinBPDToCsv() {
        String name = capture.sessionId.isEmpty() ? buildManualBaseName(editTextName.getText().toString().trim()) : capture.sessionId;
        analyzer.saveSinBPDToCsv(name, capture.mode == MODE_1 || capture.mode == -1);
    }
    public void saveWaveDataToCsv() {
        String name = capture.sessionId.isEmpty() ? buildManualBaseName(editTextName.getText().toString().trim()) : capture.sessionId;
        analyzer.saveWaveDataToCsv(name, capture.mode == MODE_1 || capture.mode == -1);
    }
    public void saveImuDataToCsv() {
        String name = capture.sessionId.isEmpty() ? buildManualBaseName(editTextName.getText().toString().trim()) : capture.sessionId;
        analyzer.saveImuDataToCsv(name, capture.mode == MODE_1 || capture.mode == -1);
    }
    
    // ===== 後方互換性のためのメソッド（必要に応じて使用） =====
    public void saveIbiToCsv() { saveIbiToCsv(-1); }
    public void saveIbiToCsv(int c) {
        String ts = new SimpleDateFormat("_HH_mm_ss",
                Locale.getDefault()).format(new Date());
        String name = (c >= 0 ? c + "_" : "") +
                editTextName.getText().toString() + capture.mode + ts;
        analyzer.saveIbiToCsv(name);
    }
    public void saveGreenValuesToCsv() {
        String ts = new SimpleDateFormat("_HH_mm_ss",
                Locale.getDefault()).format(new Date());
        analyzer.saveGreenValuesToCsv(editTextName.getText().toString()
                + capture.mode + ts);
    }
    public void saveTrainingDataToCsv() {
        String name = capture.sessionId.isEmpty() ? buildManualBaseName(editTextName.getText().toString().trim()) : capture.sessionId;
        analyzer.saveTrainingDataToCsv(name, capture.mode == MODE_1 || capture.mode == -1);
    }

}

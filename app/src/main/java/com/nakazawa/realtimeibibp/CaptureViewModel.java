package com.nakazawa.realtimeibibp;

import android.app.Application;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static com.nakazawa.realtimeibibp.MainActivity.MODE_1;
import static com.nakazawa.realtimeibibp.MainActivity.MODE_2;
import static com.nakazawa.realtimeibibp.MainActivity.MODE_3;
import static com.nakazawa.realtimeibibp.MainActivity.MODE_8;
import static com.nakazawa.realtimeibibp.MainActivity.MODE_9;
import static com.nakazawa.realtimeibibp.MainActivity.MODE_10;

public final class CaptureViewModel extends AndroidViewModel
        implements LifecycleOwner, GreenValueAnalyzer.ForcedPhaseCompletionListener {
    private final LifecycleRegistry cameraLifecycle = new LifecycleRegistry(this);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final String LOG_TAG = "RealtimeAutomation";

    final GreenValueAnalyzer analyzer;
    private final RealtimeBP bpEstimator = new RealtimeBP();
    private final SinBPDistortion sinBPDistortion = new SinBPDistortion();
    private final SinBPModel sinBPModel = new SinBPModel();

    private MainActivity activity;
    private CountDownTimer manualTimer;
    private int pendingSaves;
    private int recordingMode = -1;
    long manualMillisRemaining;
    int mode = -1;
    boolean recording;
    boolean automated;
    boolean testModeActive;
    boolean protocolCompleted;
    boolean initialIntentConsumed;
    String sessionId = "";
    TaskSelection task;

    MidiHaptic midiHapticPlayer;
    private IBIControlEnv environment;
    private DQNAgent agent1, agent2, agent3, agent4;
    private boolean isRLMode;
    private RandomStimuliGeneration randomStimuliGen;
    private final Handler randomStimuliHandler = new Handler(Looper.getMainLooper());
    private Runnable randomStimuliRunnable;
    private boolean isRandomStimuliMode;
    private ExecutorService rlExecutor;

    public CaptureViewModel(@NonNull Application application) {
        super(application);
        cameraLifecycle.setCurrentState(Lifecycle.State.CREATED);
        task = TaskSelection.legacy(application::getString);
        analyzer = new GreenValueAnalyzer(application, this);
        analyzer.setBpEstimator(bpEstimator);
        analyzer.setSinBPDistortion(sinBPDistortion);
        analyzer.setSinBPModel(sinBPModel);
        analyzer.setForcedPhaseCompletionListener(this);
        bpEstimator.setListener((sbp, dbp, sbpAvg, dbpAvg) ->
                withActivity(a -> a.renderRealtimeBp(sbp, dbp, sbpAvg, dbpAvg)));
        sinBPDistortion.setListener((sbp, dbp, sbpAvg, dbpAvg) ->
                withActivity(a -> a.renderSinBpDistortion(sbp, dbp, sbpAvg, dbpAvg)));
        sinBPModel.setListener((sbp, dbp, sbpAvg, dbpAvg) ->
                withActivity(a -> a.renderSinBpModel(sbp, dbp, sbpAvg, dbpAvg)));
    }

    @NonNull
    @Override
    public Lifecycle getLifecycle() {
        return cameraLifecycle;
    }

    void attach(MainActivity activity) {
        this.activity = activity;
    }

    void detach(MainActivity activity) {
        if (this.activity == activity) {
            this.activity = null;
            analyzer.detachViews();
        }
    }

    void setCameraVisible(boolean visible) {
        cameraLifecycle.setCurrentState(visible ? Lifecycle.State.STARTED : Lifecycle.State.CREATED);
        if (visible) {
            analyzer.startCamera();
        }
    }

    void beginRecording(String sessionId, int mode, boolean automated, TaskSelection task) {
        this.sessionId = sessionId;
        this.recordingMode = mode;
        this.automated = automated;
        this.task = task;
        recording = true;
        protocolCompleted = false;
    }

    void startManualTimer(long millis) {
        manualMillisRemaining = millis;
        manualTimer = new CountDownTimer(millis, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                manualMillisRemaining = millisUntilFinished;
                updateControls();
            }

            @Override
            public void onFinish() {
                stopAndPersist();
                Toast.makeText(getApplication(),
                        "記録を終了しました", Toast.LENGTH_SHORT).show();
            }
        };
        manualTimer.start();
    }

    boolean isSaving() {
        return pendingSaves > 0;
    }

    void stopAndPersist() {
        synchronized (analyzer) {
            if (!recording && (isSaving() || !analyzer.hasRecordedTrainingData())) {
                return;
            }
            if (recording) {
                cancelManualTimer();
                stopStimuliForMode(recordingMode);
                recording = false;
                analyzer.stopRecording();
                Toast.makeText(getApplication(), "Stop recording", Toast.LENGTH_SHORT).show();
            }
            String stoppedSessionId = sessionId;
            pendingSaves++;
            analyzer.persistRecording(stoppedSessionId, recordingMode == MODE_1 || recordingMode == -1, task,
                    () -> {
                        Log.i("AUTOMATION_SESSION", "SESSION_PERSIST_COMPLETE sessionId=" + stoppedSessionId);
                        Log.i(LOG_TAG, "stopRecordingAndPersist completed sessionId=" + stoppedSessionId);
                    },
                    () -> pendingSaves--);
        }
        updateControls();
    }

    private void cancelManualTimer() {
        if (manualTimer != null) {
            manualTimer.cancel();
            manualTimer = null;
        }
        manualMillisRemaining = 0;
    }

    @Override
    public void onForcedPhaseTimelineCompleted(String recordingId) {
        mainHandler.post(() -> {
            if (recordingId.equals(analyzer.recordingId())) {
                protocolCompleted = true;
                Log.i(LOG_TAG, "phase timeline completed; stopping sessionId=" + sessionId);
                stopAndPersist();
            }
        });
    }

    @Override
    public void onMeasurementLockRequested() {
        mainHandler.post(() -> {
            if (activity != null) {
                activity.startMeasurementLockIfNeeded();
            }
        });
    }

    @Override
    public void onMeasurementLockReleased() {
        // The Activity uses lock task throughout the measurement workflow.
        onMeasurementLockRequested();
    }

    private void updateControls() {
        withActivity(MainActivity::refreshCaptureControls);
    }

    private void withActivity(Consumer<MainActivity> render) {
        if (Looper.myLooper() != mainHandler.getLooper()) {
            mainHandler.post(() -> withActivity(render));
        } else if (activity != null) {
            render.accept(activity);
        }
    }

    void stopStimuli() {
        if (midiHapticPlayer != null) {
            midiHapticPlayer.stop();
            midiHapticPlayer = null;
        }
        if (isRLMode) {
            stopReinforcementLearning();
        }
        if (isRandomStimuliMode) {
            stopRandomStimuli();
        }
    }

    private void stopStimuliForMode(int mode) {
        if (mode >= MODE_3 && mode <= MODE_8 && midiHapticPlayer != null) {
            midiHapticPlayer.stop();
        }
        if ((mode == MODE_9 || mode == MODE_10) && isRLMode) {
            stopReinforcementLearning();
        }
        if (mode == MODE_2 && isRandomStimuliMode) {
            stopRandomStimuli();
        }
    }

    @Override
    protected void onCleared() {
        cancelManualTimer();
        stopStimuli();
        cameraLifecycle.setCurrentState(Lifecycle.State.DESTROYED);
        analyzer.close();
        mainHandler.removeCallbacksAndMessages(null);
    }

    // ===== 強化学習初期化 =====
    void initReinforcementLearning() {
        isRLMode = true;
        // 環境とエージェントの初期化
        environment = new IBIControlEnv(mode, getApplication());
        agent1 = new DQNAgent(3, 2);
        agent2 = new DQNAgent(3, 2);
        agent3 = new DQNAgent(3, 4);
        agent4 = new DQNAgent(3, 16);

        // 環境のリセット
        environment.reset();

        rlExecutor = Executors.newSingleThreadExecutor();
        startReinforcementLearning();
    }

    // ===== 強化学習ループ =====
    private void startReinforcementLearning() {
        if (!isRLMode) return;

        double currentIbi = analyzer.getCurrentIBI();
        if (currentIbi <= 0) {
            mainHandler.postDelayed(this::startReinforcementLearning, 500);
            return;
        }

        int[] state = environment.getState();
        int a1 = agent1.selectAction(state);
        int a2 = agent2.selectAction(state);
        int a3 = agent3.selectAction(state);
        int a4 = agent4.selectAction(state);

        rlExecutor.execute(() -> {
            // ── Heavy part on worker ──
            IBIControlEnv.getInfo stepInfo = environment.step(a1, a2, a3, a4);
            double newIbi = analyzer.getCurrentIBI();
            IBIControlEnv.StepResult r = environment.stepGetResult(
                    newIbi, stepInfo.checkFlag, stepInfo.stimuli, stepInfo.place);

            // store & train (heavy)  ─────
            agent1.storeExperience(state, a1, r.reward, r.state, r.done, 1.0);
            agent2.storeExperience(state, a2, r.reward, r.state, r.done, 1.0);
            agent3.storeExperience(state, a3, r.reward, r.state, r.done, 1.0);
            agent4.storeExperience(state, a4, r.reward, r.state, r.done, 1.0);

            if (stepInfo.counter % 4 == 0) {            // 学習頻度を間引く
                agent1.train(32);
                agent2.train(32);
                agent3.train(32);
                agent4.train(32);
            }

            if (r.done) environment.reset();

            // ── back to UI only forスケジューリング ──
            mainHandler.postDelayed(() -> {
                if (isRLMode) startReinforcementLearning();
            }, 100);   // 100 ms 程度で十分滑らか
        });
    }

    // ===== 強化学習停止 =====
    private void stopReinforcementLearning() {
        isRLMode = false;
        if (environment != null) environment.reset();
        if (rlExecutor != null) {
            rlExecutor.shutdown();
            rlExecutor = null;
        }
    }

    // ===== ランダム刺激開始 =====
    void startRandomStimuli() {
        isRandomStimuliMode = true;
        if (randomStimuliGen == null) {
            randomStimuliGen = new RandomStimuliGeneration(getApplication());
        }
        randomStimuliRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRandomStimuliMode) return;
                double ibi = analyzer.getCurrentIBI();
                if (ibi > 0) {
                    randomStimuliGen.randomDec2Bin(ibi);
                }
                randomStimuliHandler.postDelayed(this, 2000); // 2秒ごとに刺激
            }
        };
        randomStimuliHandler.post(randomStimuliRunnable);
    }
    // ===== ランダム刺激停止 =====
    private void stopRandomStimuli() {
        isRandomStimuliMode = false;
        if (randomStimuliHandler != null && randomStimuliRunnable != null) {
            randomStimuliHandler.removeCallbacks(randomStimuliRunnable);
        }
    }
}

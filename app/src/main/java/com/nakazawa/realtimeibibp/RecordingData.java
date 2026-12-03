package com.nakazawa.realtimeibibp;

import android.content.Context;
import android.util.Log;

import com.nakazawa.realtimeibibp.bp.RealtimeMapPpModels;
import com.nakazawa.realtimeibibp.session.BPPostprocessReplay;
import com.nakazawa.realtimeibibp.session.CsvFormatUtils;
import com.nakazawa.realtimeibibp.session.RealtimeBaselineReplay;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** The frame producer owns these buffers until stop. Exports only read them. */
final class RecordingData {
    private final Context ctx;
    private final File downloads;
    private final Consumer<String> toast;
    private final String sessionId;
    private final String subjectId;
    private final int sessionNumber;
    private final int activeMode;
    private final String appVersion;
    private final String coefficientVersion;
    private final long recordingStartTime;

    RecordingData(Context ctx, File downloads, Consumer<String> toast, String sessionId,
                  String subjectId, int sessionNumber, int mode, String appVersion,
                  String coefficientVersion, long recordingStartTime) {
        this.ctx = ctx;
        this.downloads = downloads;
        this.toast = toast;
        this.sessionId = sessionId;
        this.subjectId = subjectId;
        this.sessionNumber = sessionNumber;
        this.activeMode = mode;
        this.appVersion = appVersion;
        this.coefficientVersion = coefficientVersion;
        this.recordingStartTime = recordingStartTime;
    }

    static final class ExportState {
        final int phase;
        final List<ImuRecorder.Sample> samples;
        final int iso;
        final long exposureTime;
        final int whiteBalanceMode;
        final double focusDistance;
        final double fNumber;
        final double aperture;
        final double sensorSensitivity;
        final double colorTemperature;

        ExportState(int phase, List<ImuRecorder.Sample> samples, int iso, long exposureTime,
                    int whiteBalanceMode, double focusDistance, double fNumber, double aperture,
                    double sensorSensitivity, double colorTemperature) {
            this.phase = phase;
            this.samples = samples;
            this.iso = iso;
            this.exposureTime = exposureTime;
            this.whiteBalanceMode = whiteBalanceMode;
            this.focusDistance = focusDistance;
            this.fNumber = fNumber;
            this.aperture = aperture;
            this.sensorSensitivity = sensorSensitivity;
            this.colorTemperature = colorTemperature;
        }
    }

    // ===== 記録 =====
    final List<Double> recValue = new ArrayList<>(),
            recGreenRaw = new ArrayList<>(),
            recIbi   = new ArrayList<>(),
            recSd    = new ArrayList<>(),
            recSmIbi = new ArrayList<>(),
            recSmBpm = new ArrayList<>();
    final List<Long>   recValTs = new ArrayList<>(),
            recIbiTs = new ArrayList<>();
    final List<Double> recYMean = new ArrayList<>();
    final List<Double> recUMean = new ArrayList<>();
    final List<Double> recVMean = new ArrayList<>();
    final List<Double> recRMean = new ArrayList<>();
    final List<Double> recGMean = new ArrayList<>();
    final List<Double> recBMean = new ArrayList<>();
    final List<Double> recContactArea = new ArrayList<>();
    final List<Double> recTouchPressure = new ArrayList<>();
    final List<Double> recTouchCx = new ArrayList<>();
    final List<Double> recTouchCy = new ArrayList<>();
    final List<Double> recTouchMajor = new ArrayList<>();
    final List<Double> recTouchMinor = new ArrayList<>();
    final List<Integer> recTouchValid = new ArrayList<>();
    final List<Integer> recPhase = new ArrayList<>();
    final List<Double> recPressTarget = new ArrayList<>();
    final List<Long> recElapsedNs = new ArrayList<>();
    final List<Long> recCallbackElapsedNs = new ArrayList<>();
    final List<Integer> recVibState = new ArrayList<>();
    final List<Integer> recBurstId = new ArrayList<>();

    // ===== Sin波記録用 =====
    final List<Double> recSinWave = new ArrayList<>();  // 理想曲線の値
    final List<Double> recSinAmplitude = new ArrayList<>();  // 振幅
    final List<Double> recSinMean = new ArrayList<>();  // 平均値
    final List<Double> recSinIBI = new ArrayList<>();  // IBI
    final List<Long> recSinTs = new ArrayList<>();  // タイムスタンプ

    // ===== 学習用データ記録 =====
    final List<Long> recTrainingTs = new ArrayList<>();  // タイムスタンプ
    // Method1 (RealtimeBP) 特徴量
    final List<Double> recM1_A = new ArrayList<>();
    final List<Double> recM1_HR = new ArrayList<>();
    final List<Double> recM1_V2P_relTTP = new ArrayList<>();
    final List<Double> recM1_P2V_relTTP = new ArrayList<>();
    final List<Double> recM1_SBP = new ArrayList<>();
    final List<Double> recM1_DBP = new ArrayList<>();
    final List<Double> recM1_IbiInput = new ArrayList<>();
    final List<Double> recM1_SmoothedIbi = new ArrayList<>();
    final List<Integer> recM1_UsedSmoothedIbi = new ArrayList<>();
    final List<Double> recM1_A_Used = new ArrayList<>();
    final List<Double> recM1_HR_Used = new ArrayList<>();
    final List<Double> recM1_V2P_relTTP_Used = new ArrayList<>();
    final List<Double> recM1_P2V_relTTP_Used = new ArrayList<>();
    final List<Double> recM1_SBP_Raw = new ArrayList<>();
    final List<Double> recM1_DBP_Raw = new ArrayList<>();
    final List<Integer> recM1_ClampApplied = new ArrayList<>();
    final List<Integer> recM1_FeatureClampApplied = new ArrayList<>();
    final List<Integer> recM1_OutputValid = new ArrayList<>();
    final List<String> recM1_FeatureClampReason = new ArrayList<>();
    final List<String> recM1_RejectReason = new ArrayList<>();
    // Method2 (SinBP) 特徴量
    final List<Double> recM2_A = new ArrayList<>();
    final List<Double> recM2_HR = new ArrayList<>();
    final List<Double> recM2_V2P_relTTP = new ArrayList<>();
    final List<Double> recM2_P2V_relTTP = new ArrayList<>();
    final List<Double> recM2_E = new ArrayList<>();
    final List<Double> recM2_Stiffness = new ArrayList<>();
    final List<Double> recM2_SBP = new ArrayList<>();
    final List<Double> recM2_DBP = new ArrayList<>();
    final List<Double> recM2_Mean = new ArrayList<>();
    final List<Double> recM2_Phi = new ArrayList<>();
    final List<Double> recM2_SinPhi = new ArrayList<>();
    final List<Double> recM2_CosPhi = new ArrayList<>();
    final List<Double> recM2_FitA = new ArrayList<>();
    final List<Double> recM2_FitB = new ArrayList<>();
    final List<Double> recM2_IbiCurrent = new ArrayList<>();
    final List<Double> recM2_SmoothedIbi = new ArrayList<>();
    final List<Integer> recM2_UsedSmoothedIbi = new ArrayList<>();
    final List<Double> recM2_A_Used = new ArrayList<>();
    final List<Double> recM2_HR_Used = new ArrayList<>();
    final List<Double> recM2_V2P_relTTP_Used = new ArrayList<>();
    final List<Double> recM2_P2V_relTTP_Used = new ArrayList<>();
    final List<Double> recM2_E_Used = new ArrayList<>();
    final List<Double> recM2_Stiffness_Used = new ArrayList<>();
    final List<Integer> recM2_BeatSampleCount = new ArrayList<>();
    final List<Double> recM2_BeatMin = new ArrayList<>();
    final List<Double> recM2_BeatMax = new ArrayList<>();
    final List<Double> recM2_BeatRange = new ArrayList<>();
    final List<Double> recM2_BeatStd = new ArrayList<>();
    final List<Double> recM2_SystoleRatio = new ArrayList<>();
    final List<Double> recM2_DiastoleRatio = new ArrayList<>();
    final List<Double> recM2_SBP_Raw = new ArrayList<>();
    final List<Double> recM2_DBP_Raw = new ArrayList<>();
    final List<Double> recM2_SBP_Base = new ArrayList<>();
    final List<Double> recM2_DBP_Base = new ArrayList<>();
    final List<Double> recM2_SBP_Correction = new ArrayList<>();
    final List<Double> recM2_DBP_Correction = new ArrayList<>();
    final List<Double> recM2_SBP_AttemptFinal = new ArrayList<>();
    final List<Double> recM2_DBP_AttemptFinal = new ArrayList<>();
    final List<Integer> recM2_ConstraintApplied = new ArrayList<>();
    final List<Integer> recM2_ClampApplied = new ArrayList<>();
    final List<Integer> recM2_FeatureClampApplied = new ArrayList<>();
    final List<Integer> recM2_OutputValid = new ArrayList<>();
    final List<String> recM2_FeatureClampReason = new ArrayList<>();
    final List<String> recM2_RejectReason = new ArrayList<>();
    // Method3 (SinBP_M) 特徴量
    final List<Double> recM3_A = new ArrayList<>();
    final List<Double> recM3_HR = new ArrayList<>();
    final List<Double> recM3_Mean = new ArrayList<>();
    final List<Double> recM3_Phi = new ArrayList<>();
    final List<Double> recM3_SBP = new ArrayList<>();
    final List<Double> recM3_DBP = new ArrayList<>();
    final List<Double> recM3_SinPhi = new ArrayList<>();
    final List<Double> recM3_CosPhi = new ArrayList<>();
    final List<Double> recM3_FitA = new ArrayList<>();
    final List<Double> recM3_FitB = new ArrayList<>();
    final List<Double> recM3_FitRMSE = new ArrayList<>();
    final List<Double> recM3_IbiCurrent = new ArrayList<>();
    final List<Double> recM3_SmoothedIbi = new ArrayList<>();
    final List<Integer> recM3_UsedSmoothedIbi = new ArrayList<>();
    final List<Double> recM3_A_Used = new ArrayList<>();
    final List<Double> recM3_HR_Used = new ArrayList<>();
    final List<Double> recM3_Mean_Used = new ArrayList<>();
    final List<Double> recM3_SinPhi_Used = new ArrayList<>();
    final List<Double> recM3_CosPhi_Used = new ArrayList<>();
    final List<Integer> recM3_BeatSampleCount = new ArrayList<>();
    final List<Double> recM3_BeatMin = new ArrayList<>();
    final List<Double> recM3_BeatMax = new ArrayList<>();
    final List<Double> recM3_BeatRange = new ArrayList<>();
    final List<Double> recM3_BeatStd = new ArrayList<>();
    final List<Double> recM3_SystoleRatio = new ArrayList<>();
    final List<Double> recM3_DiastoleRatio = new ArrayList<>();
    final List<Double> recM3_SBP_Raw = new ArrayList<>();
    final List<Double> recM3_DBP_Raw = new ArrayList<>();
    final List<Double> recM3_SBP_AttemptFinal = new ArrayList<>();
    final List<Double> recM3_DBP_AttemptFinal = new ArrayList<>();
    final List<Integer> recM3_ConstraintApplied = new ArrayList<>();
    final List<Integer> recM3_ClampApplied = new ArrayList<>();
    final List<Integer> recM3_FeatureClampApplied = new ArrayList<>();
    final List<Integer> recM3_OutputValid = new ArrayList<>();
    final List<String> recM3_FeatureClampReason = new ArrayList<>();
    final List<String> recM3_RejectReason = new ArrayList<>();
    final List<Integer> recBeatIndex = new ArrayList<>();
    final List<Integer> recModeIndex = new ArrayList<>();
    final List<Integer> recIso = new ArrayList<>();
    final List<Long> recExposureTime = new ArrayList<>();
    final List<Integer> recWhiteBalanceMode = new ArrayList<>();
    final List<Double> recFocusDistance = new ArrayList<>();
    final List<Double> recFNumber = new ArrayList<>();
    final List<Double> recAperture = new ArrayList<>();
    final List<Double> recSensorSensitivity = new ArrayList<>();
    final List<Double> recColorTemperature = new ArrayList<>();
    final List<Integer> recFps = new ArrayList<>();
    final List<Integer> recIsValidBeat = new ArrayList<>();
    final List<Integer> recArtifactFlag = new ArrayList<>();
    final List<Double> recBeatMedianContactArea = new ArrayList<>();
    final List<Double> recBeatMedianTouchPressure = new ArrayList<>();
    final List<Double> recBeatMedianYMean = new ArrayList<>();
    final List<Double> recBeatMedianUMean = new ArrayList<>();
    final List<Double> recBeatMedianVMean = new ArrayList<>();
    final List<Integer> recBeatPhase = new ArrayList<>();

    private double computeVibDutyForBeat(int beatIndex) {
        if (beatIndex < 0 || beatIndex >= recTrainingTs.size() || recValTs.isEmpty() || recVibState.isEmpty()) {
            return 0.0;
        }
        long beatEndMs = recTrainingTs.get(beatIndex);
        long beatStartMs = beatIndex > 0 ? recTrainingTs.get(beatIndex - 1) : Long.MIN_VALUE;
        int total = 0;
        int on = 0;
        int maxSize = Math.min(recValTs.size(), recVibState.size());
        for (int i = 0; i < maxSize; i++) {
            long tMs = recValTs.get(i);
            if (tMs > beatStartMs && tMs <= beatEndMs) {
                total++;
                if (recVibState.get(i) == VibrationBurstController.STATE_ON) {
                    on++;
                }
            }
        }
        return total > 0 ? on / (double) total : 0.0;
    }

    private double computeImuAccelRmsOnMedianForBeat(int beatIndex, List<ImuRecorder.Sample> samples) {
        if (beatIndex < 0 || beatIndex >= recTrainingTs.size()) {
            return 0.0;
        }
        long beatEndMs = recTrainingTs.get(beatIndex);
        long beatStartMs = beatIndex > 0 ? recTrainingTs.get(beatIndex - 1) : beatEndMs - 1500L;
        long startElapsedNs = findClosestElapsedNsForWallTime(beatStartMs);
        long endElapsedNs = findClosestElapsedNsForWallTime(beatEndMs);
        return ImuRecorder.computeAccelRmsOnMedian(samples, startElapsedNs, endElapsedNs);
    }

    private long findClosestElapsedNsForWallTime(long wallTimeMs) {
        int maxSize = Math.min(recValTs.size(), recElapsedNs.size());
        if (maxSize <= 0) {
            return 0L;
        }
        long bestDiff = Long.MAX_VALUE;
        long bestElapsedNs = recElapsedNs.get(0);
        for (int i = 0; i < maxSize; i++) {
            long diff = Math.abs(recValTs.get(i) - wallTimeMs);
            if (diff < bestDiff) {
                bestDiff = diff;
                bestElapsedNs = recElapsedNs.get(i);
            }
        }
        return bestElapsedNs;
    }

    RecordingData copyTrainingData() {
        RecordingData copy = new RecordingData(ctx, downloads, toast, sessionId, subjectId,
                sessionNumber, activeMode, appVersion, coefficientVersion, recordingStartTime);
        copy.recValTs.addAll(recValTs);
        copy.recElapsedNs.addAll(recElapsedNs);
        copy.recVibState.addAll(recVibState);
        copy.recTrainingTs.addAll(recTrainingTs);
        copy.recM1_A.addAll(recM1_A);
        copy.recM1_HR.addAll(recM1_HR);
        copy.recM1_V2P_relTTP.addAll(recM1_V2P_relTTP);
        copy.recM1_P2V_relTTP.addAll(recM1_P2V_relTTP);
        copy.recM1_SBP.addAll(recM1_SBP);
        copy.recM1_DBP.addAll(recM1_DBP);
        copy.recM1_IbiInput.addAll(recM1_IbiInput);
        copy.recM1_SmoothedIbi.addAll(recM1_SmoothedIbi);
        copy.recM1_UsedSmoothedIbi.addAll(recM1_UsedSmoothedIbi);
        copy.recM1_A_Used.addAll(recM1_A_Used);
        copy.recM1_HR_Used.addAll(recM1_HR_Used);
        copy.recM1_V2P_relTTP_Used.addAll(recM1_V2P_relTTP_Used);
        copy.recM1_P2V_relTTP_Used.addAll(recM1_P2V_relTTP_Used);
        copy.recM1_SBP_Raw.addAll(recM1_SBP_Raw);
        copy.recM1_DBP_Raw.addAll(recM1_DBP_Raw);
        copy.recM1_ClampApplied.addAll(recM1_ClampApplied);
        copy.recM1_FeatureClampApplied.addAll(recM1_FeatureClampApplied);
        copy.recM1_OutputValid.addAll(recM1_OutputValid);
        copy.recM1_FeatureClampReason.addAll(recM1_FeatureClampReason);
        copy.recM1_RejectReason.addAll(recM1_RejectReason);
        copy.recM2_A.addAll(recM2_A);
        copy.recM2_HR.addAll(recM2_HR);
        copy.recM2_V2P_relTTP.addAll(recM2_V2P_relTTP);
        copy.recM2_P2V_relTTP.addAll(recM2_P2V_relTTP);
        copy.recM2_E.addAll(recM2_E);
        copy.recM2_Stiffness.addAll(recM2_Stiffness);
        copy.recM2_SBP.addAll(recM2_SBP);
        copy.recM2_DBP.addAll(recM2_DBP);
        copy.recM2_Mean.addAll(recM2_Mean);
        copy.recM2_Phi.addAll(recM2_Phi);
        copy.recM2_SinPhi.addAll(recM2_SinPhi);
        copy.recM2_CosPhi.addAll(recM2_CosPhi);
        copy.recM2_FitA.addAll(recM2_FitA);
        copy.recM2_FitB.addAll(recM2_FitB);
        copy.recM2_IbiCurrent.addAll(recM2_IbiCurrent);
        copy.recM2_SmoothedIbi.addAll(recM2_SmoothedIbi);
        copy.recM2_UsedSmoothedIbi.addAll(recM2_UsedSmoothedIbi);
        copy.recM2_A_Used.addAll(recM2_A_Used);
        copy.recM2_HR_Used.addAll(recM2_HR_Used);
        copy.recM2_V2P_relTTP_Used.addAll(recM2_V2P_relTTP_Used);
        copy.recM2_P2V_relTTP_Used.addAll(recM2_P2V_relTTP_Used);
        copy.recM2_E_Used.addAll(recM2_E_Used);
        copy.recM2_Stiffness_Used.addAll(recM2_Stiffness_Used);
        copy.recM2_BeatSampleCount.addAll(recM2_BeatSampleCount);
        copy.recM2_BeatMin.addAll(recM2_BeatMin);
        copy.recM2_BeatMax.addAll(recM2_BeatMax);
        copy.recM2_BeatRange.addAll(recM2_BeatRange);
        copy.recM2_BeatStd.addAll(recM2_BeatStd);
        copy.recM2_SystoleRatio.addAll(recM2_SystoleRatio);
        copy.recM2_DiastoleRatio.addAll(recM2_DiastoleRatio);
        copy.recM2_SBP_Raw.addAll(recM2_SBP_Raw);
        copy.recM2_DBP_Raw.addAll(recM2_DBP_Raw);
        copy.recM2_SBP_Base.addAll(recM2_SBP_Base);
        copy.recM2_DBP_Base.addAll(recM2_DBP_Base);
        copy.recM2_SBP_Correction.addAll(recM2_SBP_Correction);
        copy.recM2_DBP_Correction.addAll(recM2_DBP_Correction);
        copy.recM2_SBP_AttemptFinal.addAll(recM2_SBP_AttemptFinal);
        copy.recM2_DBP_AttemptFinal.addAll(recM2_DBP_AttemptFinal);
        copy.recM2_ConstraintApplied.addAll(recM2_ConstraintApplied);
        copy.recM2_ClampApplied.addAll(recM2_ClampApplied);
        copy.recM2_FeatureClampApplied.addAll(recM2_FeatureClampApplied);
        copy.recM2_OutputValid.addAll(recM2_OutputValid);
        copy.recM2_FeatureClampReason.addAll(recM2_FeatureClampReason);
        copy.recM2_RejectReason.addAll(recM2_RejectReason);
        copy.recM3_A.addAll(recM3_A);
        copy.recM3_HR.addAll(recM3_HR);
        copy.recM3_Mean.addAll(recM3_Mean);
        copy.recM3_Phi.addAll(recM3_Phi);
        copy.recM3_SBP.addAll(recM3_SBP);
        copy.recM3_DBP.addAll(recM3_DBP);
        copy.recM3_SinPhi.addAll(recM3_SinPhi);
        copy.recM3_CosPhi.addAll(recM3_CosPhi);
        copy.recM3_FitA.addAll(recM3_FitA);
        copy.recM3_FitB.addAll(recM3_FitB);
        copy.recM3_FitRMSE.addAll(recM3_FitRMSE);
        copy.recM3_IbiCurrent.addAll(recM3_IbiCurrent);
        copy.recM3_SmoothedIbi.addAll(recM3_SmoothedIbi);
        copy.recM3_UsedSmoothedIbi.addAll(recM3_UsedSmoothedIbi);
        copy.recM3_A_Used.addAll(recM3_A_Used);
        copy.recM3_HR_Used.addAll(recM3_HR_Used);
        copy.recM3_Mean_Used.addAll(recM3_Mean_Used);
        copy.recM3_SinPhi_Used.addAll(recM3_SinPhi_Used);
        copy.recM3_CosPhi_Used.addAll(recM3_CosPhi_Used);
        copy.recM3_BeatSampleCount.addAll(recM3_BeatSampleCount);
        copy.recM3_BeatMin.addAll(recM3_BeatMin);
        copy.recM3_BeatMax.addAll(recM3_BeatMax);
        copy.recM3_BeatRange.addAll(recM3_BeatRange);
        copy.recM3_BeatStd.addAll(recM3_BeatStd);
        copy.recM3_SystoleRatio.addAll(recM3_SystoleRatio);
        copy.recM3_DiastoleRatio.addAll(recM3_DiastoleRatio);
        copy.recM3_SBP_Raw.addAll(recM3_SBP_Raw);
        copy.recM3_DBP_Raw.addAll(recM3_DBP_Raw);
        copy.recM3_SBP_AttemptFinal.addAll(recM3_SBP_AttemptFinal);
        copy.recM3_DBP_AttemptFinal.addAll(recM3_DBP_AttemptFinal);
        copy.recM3_ConstraintApplied.addAll(recM3_ConstraintApplied);
        copy.recM3_ClampApplied.addAll(recM3_ClampApplied);
        copy.recM3_FeatureClampApplied.addAll(recM3_FeatureClampApplied);
        copy.recM3_OutputValid.addAll(recM3_OutputValid);
        copy.recM3_FeatureClampReason.addAll(recM3_FeatureClampReason);
        copy.recM3_RejectReason.addAll(recM3_RejectReason);
        copy.recBeatIndex.addAll(recBeatIndex);
        copy.recModeIndex.addAll(recModeIndex);
        copy.recIso.addAll(recIso);
        copy.recExposureTime.addAll(recExposureTime);
        copy.recWhiteBalanceMode.addAll(recWhiteBalanceMode);
        copy.recFocusDistance.addAll(recFocusDistance);
        copy.recFNumber.addAll(recFNumber);
        copy.recAperture.addAll(recAperture);
        copy.recSensorSensitivity.addAll(recSensorSensitivity);
        copy.recColorTemperature.addAll(recColorTemperature);
        copy.recFps.addAll(recFps);
        copy.recIsValidBeat.addAll(recIsValidBeat);
        copy.recArtifactFlag.addAll(recArtifactFlag);
        copy.recBeatMedianContactArea.addAll(recBeatMedianContactArea);
        copy.recBeatMedianTouchPressure.addAll(recBeatMedianTouchPressure);
        copy.recBeatMedianYMean.addAll(recBeatMedianYMean);
        copy.recBeatMedianUMean.addAll(recBeatMedianUMean);
        copy.recBeatMedianVMean.addAll(recBeatMedianVMean);
        copy.recBeatPhase.addAll(recBeatPhase);
        return copy;
    }

    void saveSession(String name, boolean isMode1, ExportState state,
                     RecordingPersistence.Metadata metadata, Runnable complete) throws IOException {
        saveRawDataToCsv(name, isMode1);
        saveRTBPToCsv(name, isMode1);
        saveSinBPMToCsv(name, isMode1);
        saveSinBPDToCsv(name, isMode1);
        RecordingPersistence.writeDataFiles(
                () -> saveWaveDataToCsv(name, isMode1),
                () -> saveImuDataToCsv(name, isMode1, state.samples),
                () -> saveTrainingDataToCsv(name, isMode1, true, state));
        saveMetadata(name, isMode1, metadata.json());
        complete.run();
    }

    private void saveMetadata(String name, boolean isMode1, String json) throws IOException {
        String fileName = name + "_meta.json";
        RecordingPersistence.write(new File(downloads, fileName), json);
        saveToPCIfConnected(name, fileName, json, isMode1);
    }

    // ===== PCへの保存パス検出 =====
    private File getPCSaveDirectory(String baseName) {
        // USB接続時にアクセス可能なパスを検出
        // macOSの場合、Android File Transfer経由でアクセス可能なパスを試す
        String[] possiblePaths = {
            "/storage/emulated/0/Android/data/com.nakazawa.realtimeibibp/files/PC_Sync",
            "/storage/emulated/0/Download/PC_Sync",
            "/mnt/usb",
            "/storage/usb",
            "/mnt/media_rw"
        };

        for (String path : possiblePaths) {
            File dir = new File(path);
            if (dir.exists() && dir.canWrite()) {
                File targetDir = new File(dir, "Analysis/Data/Smartphone/" + baseName);
                if (targetDir.mkdirs() || targetDir.exists()) {
                    return targetDir;
                }
            }
        }

        // フォールバック: 外部ストレージのDownloadフォルダ内にPC_Syncフォルダを作成
        File downloadFolder = downloads;
        File pcSyncFolder = new File(downloadFolder, "PC_Sync/Analysis/Data/Smartphone/" + baseName);
        if (pcSyncFolder.mkdirs() || pcSyncFolder.exists()) {
            return pcSyncFolder;
        }

        return null; // PCへの保存ができない場合
    }

    // ===== ファイルをPCにも保存 =====
    private void saveToPCIfConnected(String baseName, String fileName, String csvContent, boolean isMode1) {
        if (!isMode1) return; // mode-1の時のみ

        File pcDir = getPCSaveDirectory(baseName);
        if (pcDir != null) {
            try {
                File pcFile = new File(pcDir, fileName);
                try (FileWriter writer = new FileWriter(pcFile)) {
                    writer.write(csvContent);
                }
                Log.d("GreenValueAnalyzer", "PCに保存成功: " + pcFile.getAbsolutePath());
            } catch (IOException e) {
                Log.e("GreenValueAnalyzer", "PCへの保存失敗", e);
            }
        }
    }

    // ===== 元データCSV保存 =====
    void saveRawDataToCsv(String name, boolean isMode1) {
        File downloadFolder = downloads;
        File csvFile = new File(downloadFolder, name + "_元データ.csv");

        if (recValue.isEmpty() && recIbi.isEmpty()) {
            toast.accept("記録された元データがありません");
            return;
        }

        StringBuilder csvContent = new StringBuilder();
        csvContent.append("経過時間_秒, Green, IBI, Smoothed_IBI, bpmSD, Smoothed_BPM\n");

        // IBIデータとGreenデータをマージして保存
        // IBIデータを基準に、対応するGreen値を探す
        for (int i = 0; i < recIbi.size(); i++) {
            // 開始時点からの経過時間（秒）を計算
            double elapsedSeconds = (recordingStartTime > 0) ?
                (recIbiTs.get(i) - recordingStartTime) / 1000.0 : 0.0;

            // 対応するGreen値を探す（タイムスタンプが最も近いもの）
            double greenValue = 0.0;
            if (!recValue.isEmpty() && !recValTs.isEmpty()) {
                long ibiTime = recIbiTs.get(i);
                long minDiff = Long.MAX_VALUE;
                int closestIdx = 0;
                for (int j = 0; j < recValTs.size(); j++) {
                    long diff = Math.abs(recValTs.get(j) - ibiTime);
                    if (diff < minDiff) {
                        minDiff = diff;
                        closestIdx = j;
                    }
                }
                if (minDiff < 1000) { // 1秒以内
                    greenValue = recValue.get(closestIdx);
                }
            }

            csvContent.append(String.format(Locale.getDefault(), "%.3f", elapsedSeconds)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", greenValue)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", recIbi.get(i))).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recSmIbi.size() ? recSmIbi.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recSd.size() ? recSd.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recSmBpm.size() ? recSmBpm.get(i) : 0.0))
                    .append("\n");
        }

        try (FileWriter writer = new FileWriter(csvFile)) {
            writer.write(csvContent.toString());
            toast.accept("元データ 保存完了");
        } catch (IOException e) {
            e.printStackTrace();
            toast.accept("元データ 保存失敗");
        }

        // PCにも保存（mode-1の場合）
        String baseName = name; // ファイル名から共通部分を抽出（拡張子とサフィックスを除く）
        saveToPCIfConnected(baseName, name + "_元データ.csv", csvContent.toString(), isMode1);
    }

    // ===== Wave Data CSV保存 =====
    void saveWaveDataToCsv(String name, boolean isMode1) throws IOException {
        File downloadFolder = downloads;
        File csvFile = new File(downloadFolder, name + "_Wave_Data.csv");

        StringBuilder csvContent = new StringBuilder();
        csvContent.append("経過時間_秒, Green, SinWave, Y_mean, U_mean, V_mean, R_mean, G_mean, B_mean, contact_area, touch_pressure, touch_cx, touch_cy, touch_major, touch_minor, touch_valid, phase, press_target, t_elapsed_ns, t_callback_elapsed_ns, vib_state, burst_id, green_raw\n");

        // Green値とSinWave値を時間でマッチング
        for (int i = 0; i < recValue.size(); i++) {
            // 開始時点からの経過時間（秒）を計算
            double elapsedSeconds = (recordingStartTime > 0) ?
                (recValTs.get(i) - recordingStartTime) / 1000.0 : 0.0;

            double greenValue = recValue.get(i);

            // 記録時点で保存したSinWave値をそのまま利用（UIで表示される理想波形と一致）
            double sinWaveValue = 0.0;
            if (i < recSinWave.size() && !Double.isNaN(recSinWave.get(i))) {
                sinWaveValue = recSinWave.get(i);
            }

            csvContent.append(String.format(Locale.getDefault(), "%.3f", elapsedSeconds)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", greenValue)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", sinWaveValue)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recYMean.size() ? recYMean.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recUMean.size() ? recUMean.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recVMean.size() ? recVMean.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recRMean.size() ? recRMean.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recGMean.size() ? recGMean.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recBMean.size() ? recBMean.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recContactArea.size() ? recContactArea.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recTouchPressure.size() ? recTouchPressure.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recTouchCx.size() ? recTouchCx.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recTouchCy.size() ? recTouchCy.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recTouchMajor.size() ? recTouchMajor.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recTouchMinor.size() ? recTouchMinor.get(i) : 0.0)).append(", ")
                    .append(i < recTouchValid.size() ? recTouchValid.get(i) : 0).append(", ")
                    .append(i < recPhase.size() ? recPhase.get(i) : GreenValueAnalyzer.PHASE_PLACEMENT).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recPressTarget.size() ? recPressTarget.get(i) : 0.0)).append(", ")
                    .append(i < recElapsedNs.size() ? recElapsedNs.get(i) : 0L).append(", ")
                    .append(i < recCallbackElapsedNs.size() ? recCallbackElapsedNs.get(i) : 0L).append(", ")
                    .append(i < recVibState.size() ? recVibState.get(i) : VibrationBurstController.STATE_OFF).append(", ")
                    .append(i < recBurstId.size() ? recBurstId.get(i) : 0).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recGreenRaw.size() ? recGreenRaw.get(i) : 0.0))
                    .append("\n");
        }

        try {
            RecordingPersistence.write(csvFile, csvContent.toString());
        } catch (IOException e) {
            toast.accept("Waveデータ 保存失敗");
            throw e;
        }
        toast.accept("Waveデータ 保存完了");

        // PCにも保存（mode-1の場合）
        saveToPCIfConnected(name, name + "_Wave_Data.csv", csvContent.toString(), isMode1);
    }

    // ===== IMU Data CSV保存 =====
    void saveImuDataToCsv(String name, boolean isMode1, List<ImuRecorder.Sample> samples) throws IOException {
        File downloadFolder = downloads;
        File csvFile = new File(downloadFolder, name + "_IMU_Data.csv");
        String csvContent = ImuRecorder.buildCsv(samples);

        try {
            RecordingPersistence.write(csvFile, csvContent);
        } catch (IOException e) {
            toast.accept("IMUデータ 保存失敗");
            throw e;
        }
        toast.accept("IMUデータ 保存完了");

        saveToPCIfConnected(name, name + "_IMU_Data.csv", csvContent, isMode1);
    }

    // ===== RTBP専用CSV保存 =====
    void saveRTBPToCsv(String name, boolean isMode1) {
        File downloadFolder = downloads;
        File csvFile = new File(downloadFolder, name + "_RTBP.csv");
        List<BPPostProcessor.Result> postResults = BPPostprocessReplay.buildSeries(
                BPPostProcessor.Method.RTBP,
                recTrainingTs.size(),
                recM1_SBP,
                recM1_DBP,
                recM1_OutputValid,
                recM1_RejectReason);
        double[] postCoefficients = BPPostProcessor.getCalibrationCoefficients(BPPostProcessor.Method.RTBP);

        if (recTrainingTs.isEmpty() || recM1_A.isEmpty()) {
            toast.accept("記録されたRTBPデータがありません");
            return;
        }

        StringBuilder csvContent = new StringBuilder();
        csvContent.append("経過時間_秒, A, HR, V2P_relTTP, P2V_relTTP, A_used, HR_used, V2P_relTTP_used, P2V_relTTP_used, SBP, DBP, SBP_process, DBP_process, IBI_input_ms, IBI_smoothed_ms, used_smoothed_ibi, SBP_raw, DBP_raw, clamp_applied, feature_clamp_applied, output_valid, feature_clamp_reason, reject_reason, MAP_raw, PP_raw, MAP_smoothed, PP_smoothed, MAP_calibrated, PP_calibrated, SBP_smoothed, DBP_smoothed, SBP_calibrated, DBP_calibrated, postprocess_applied, POST_map_a, POST_map_b, POST_pp_a, POST_pp_b, POST_alpha_map, POST_alpha_pp\n");

        int maxSize = recTrainingTs.size();
        for (int i = 0; i < maxSize; i++) {
            BPPostProcessor.Result postResult = BPPostprocessReplay.getResult(postResults, i);
            // 開始時点からの経過時間（秒）を計算
            double elapsedSeconds = (recordingStartTime > 0) ?
                (recTrainingTs.get(i) - recordingStartTime) / 1000.0 : 0.0;

            csvContent.append(String.format(Locale.getDefault(), "%.3f", elapsedSeconds)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_A.size() ? recM1_A.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_HR.size() ? recM1_HR.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_V2P_relTTP.size() ? recM1_V2P_relTTP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_P2V_relTTP.size() ? recM1_P2V_relTTP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_A_Used.size() ? recM1_A_Used.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_HR_Used.size() ? recM1_HR_Used.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_V2P_relTTP_Used.size() ? recM1_V2P_relTTP_Used.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_P2V_relTTP_Used.size() ? recM1_P2V_relTTP_Used.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM1_SBP.size() ? recM1_SBP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM1_DBP.size() ? recM1_DBP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM1_SBP.size() ? recM1_SBP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM1_DBP.size() ? recM1_DBP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_IbiInput.size() ? recM1_IbiInput.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM1_SmoothedIbi.size() ? recM1_SmoothedIbi.get(i) : 0.0)).append(", ")
                    .append(i < recM1_UsedSmoothedIbi.size() ? recM1_UsedSmoothedIbi.get(i) : 0).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM1_SBP_Raw.size() ? recM1_SBP_Raw.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM1_DBP_Raw.size() ? recM1_DBP_Raw.get(i) : 0.0)).append(", ")
                    .append(i < recM1_ClampApplied.size() ? recM1_ClampApplied.get(i) : 0).append(", ")
                    .append(i < recM1_FeatureClampApplied.size() ? recM1_FeatureClampApplied.get(i) : 0).append(", ")
                    .append(i < recM1_OutputValid.size() ? recM1_OutputValid.get(i) : 0).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(i < recM1_FeatureClampReason.size() ? recM1_FeatureClampReason.get(i) : "missing")).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(i < recM1_RejectReason.size() ? recM1_RejectReason.get(i) : "missing")).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.mapRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.ppRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.mapSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.ppSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.mapCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.ppCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.sbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.dbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.sbpCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.dbpCalibrated)).append(", ")
                    .append(postResult.postprocessApplied).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[0])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[1])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[2])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[3])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaMap())).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaPp()))
                    .append("\n");
        }

        try (FileWriter writer = new FileWriter(csvFile)) {
            writer.write(csvContent.toString());
            toast.accept("RTBPデータ 保存完了");
        } catch (IOException e) {
            e.printStackTrace();
            toast.accept("RTBPデータ 保存失敗");
        }

        // PCにも保存（mode-1の場合）
        saveToPCIfConnected(name, name + "_RTBP.csv", csvContent.toString(), isMode1);
    }

    // ===== SinBP(M)専用CSV保存 =====
    void saveSinBPMToCsv(String name, boolean isMode1) {
        File downloadFolder = downloads;
        File csvFile = new File(downloadFolder, name + "_SinBP_M.csv");
        List<BPPostProcessor.Result> postResults = BPPostprocessReplay.buildSeries(
                BPPostProcessor.Method.SIN_BP_M,
                recTrainingTs.size(),
                recM3_SBP,
                recM3_DBP,
                recM3_OutputValid,
                recM3_RejectReason);
        double[] postCoefficients = BPPostProcessor.getCalibrationCoefficients(BPPostProcessor.Method.SIN_BP_M);

        if (recTrainingTs.isEmpty() || recM3_A.isEmpty()) {
            toast.accept("記録されたSinBP(M)データがありません");
            return;
        }

        StringBuilder csvContent = new StringBuilder();
        csvContent.append("経過時間_秒, A, HR, Mean, Phi, A_used, HR_used, Mean_used, sinPhi_used, cosPhi_used, SBP, DBP, SBP_process, DBP_process, sinPhi, cosPhi, fit_a, fit_b, fit_rmse, IBI_current_ms, IBI_smoothed_ms, used_smoothed_ibi, beat_sample_count, beat_min, beat_max, beat_range, beat_std, systole_ratio, diastole_ratio, SBP_raw, DBP_raw, SBP_attempt_final, DBP_attempt_final, constraint_applied, clamp_applied, feature_clamp_applied, output_valid, feature_clamp_reason, reject_reason, MAP_raw, PP_raw, MAP_smoothed, PP_smoothed, MAP_calibrated, PP_calibrated, SBP_smoothed, DBP_smoothed, SBP_calibrated, DBP_calibrated, postprocess_applied, POST_map_a, POST_map_b, POST_pp_a, POST_pp_b, POST_alpha_map, POST_alpha_pp\n");

        int maxSize = recTrainingTs.size();
        for (int i = 0; i < maxSize; i++) {
            BPPostProcessor.Result postResult = BPPostprocessReplay.getResult(postResults, i);
            // 開始時点からの経過時間（秒）を計算
            double elapsedSeconds = (recordingStartTime > 0) ?
                (recTrainingTs.get(i) - recordingStartTime) / 1000.0 : 0.0;

            csvContent.append(String.format(Locale.getDefault(), "%.3f", elapsedSeconds)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_A.size() ? recM3_A.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_HR.size() ? recM3_HR.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_Mean.size() ? recM3_Mean.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_Phi.size() ? recM3_Phi.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_A_Used.size() ? recM3_A_Used.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_HR_Used.size() ? recM3_HR_Used.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_Mean_Used.size() ? recM3_Mean_Used.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_SinPhi_Used.size() ? recM3_SinPhi_Used.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_CosPhi_Used.size() ? recM3_CosPhi_Used.get(i) : 1.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM3_SBP.size() ? recM3_SBP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM3_DBP.size() ? recM3_DBP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM3_SBP.size() ? recM3_SBP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM3_DBP.size() ? recM3_DBP.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_SinPhi.size() ? recM3_SinPhi.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_CosPhi.size() ? recM3_CosPhi.get(i) : 1.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_FitA.size() ? recM3_FitA.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_FitB.size() ? recM3_FitB.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_FitRMSE.size() ? recM3_FitRMSE.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_IbiCurrent.size() ? recM3_IbiCurrent.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_SmoothedIbi.size() ? recM3_SmoothedIbi.get(i) : 0.0)).append(", ")
                    .append(i < recM3_UsedSmoothedIbi.size() ? recM3_UsedSmoothedIbi.get(i) : 0).append(", ")
                    .append(i < recM3_BeatSampleCount.size() ? recM3_BeatSampleCount.get(i) : 0).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_BeatMin.size() ? recM3_BeatMin.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_BeatMax.size() ? recM3_BeatMax.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_BeatRange.size() ? recM3_BeatRange.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_BeatStd.size() ? recM3_BeatStd.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_SystoleRatio.size() ? recM3_SystoleRatio.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recM3_DiastoleRatio.size() ? recM3_DiastoleRatio.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM3_SBP_Raw.size() ? recM3_SBP_Raw.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM3_DBP_Raw.size() ? recM3_DBP_Raw.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM3_SBP_AttemptFinal.size() ? recM3_SBP_AttemptFinal.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recM3_DBP_AttemptFinal.size() ? recM3_DBP_AttemptFinal.get(i) : 0.0)).append(", ")
                    .append(i < recM3_ConstraintApplied.size() ? recM3_ConstraintApplied.get(i) : 0).append(", ")
                    .append(i < recM3_ClampApplied.size() ? recM3_ClampApplied.get(i) : 0).append(", ")
                    .append(i < recM3_FeatureClampApplied.size() ? recM3_FeatureClampApplied.get(i) : 0).append(", ")
                    .append(i < recM3_OutputValid.size() ? recM3_OutputValid.get(i) : 0).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(i < recM3_FeatureClampReason.size() ? recM3_FeatureClampReason.get(i) : "missing")).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(i < recM3_RejectReason.size() ? recM3_RejectReason.get(i) : "missing")).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.mapRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.ppRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.mapSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.ppSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.mapCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.ppCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.sbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.dbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.sbpCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.dbpCalibrated)).append(", ")
                    .append(postResult.postprocessApplied).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[0])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[1])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[2])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[3])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaMap())).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaPp()))
                    .append("\n");
        }

        try (FileWriter writer = new FileWriter(csvFile)) {
            writer.write(csvContent.toString());
            toast.accept("SinBP(M)データ 保存完了");
        } catch (IOException e) {
            e.printStackTrace();
            toast.accept("SinBP(M)データ 保存失敗");
        }

        // PCにも保存（mode-1の場合）
        saveToPCIfConnected(name, name + "_SinBP_M.csv", csvContent.toString(), isMode1);
    }

    // ===== SinBP(D)専用CSV保存 =====
    void saveSinBPDToCsv(String name, boolean isMode1) {
        File downloadFolder = downloads;
        File csvFile = new File(downloadFolder, name + "_SinBP_D.csv");
        List<BPPostProcessor.Result> postResults = BPPostprocessReplay.buildSeries(
                BPPostProcessor.Method.SIN_BP_D,
                recTrainingTs.size(),
                recM2_SBP,
                recM2_DBP,
                recM2_OutputValid,
                recM2_RejectReason);
        double[] postCoefficients = BPPostProcessor.getCalibrationCoefficients(BPPostProcessor.Method.SIN_BP_D);
        BPPostProcessor eOnlyPostProcessor = new BPPostProcessor(BPPostProcessor.Method.SIN_BP_D);
        BPPostProcessor e2PostProcessor = new BPPostProcessor(BPPostProcessor.Method.SIN_BP_D);
        BPPostProcessor localAPostProcessor = new BPPostProcessor(BPPostProcessor.Method.SIN_BP_D);
        double[] m2SbpCoefficients = SinBPDistortion.getSbpCoefficients();
        double[] m2DbpCoefficients = SinBPDistortion.getDbpCoefficients();
        double[] m2SbpBaseCoefficients = SinBPDistortion.getSbpBaseCoefficients();
        double[] m2DbpBaseCoefficients = SinBPDistortion.getDbpBaseCoefficients();
        double[] m2SbpCorrectionCoefficients = SinBPDistortion.getSbpCorrectionCoefficients();
        double[] m2DbpCorrectionCoefficients = SinBPDistortion.getDbpCorrectionCoefficients();

        if (recTrainingTs.isEmpty() || recM2_A.isEmpty()) {
            toast.accept("記録されたSinBP(D)データがありません");
            return;
        }

        StringBuilder csvContent = new StringBuilder();
        csvContent.append("経過時間_秒, A, HR, V2P_relTTP, P2V_relTTP, E, Stiffness, A_used, HR_used, V2P_relTTP_used, P2V_relTTP_used, E_used, Stiffness_used, ")
                .append("SBP, DBP, SBP_process, DBP_process, Mean, Phi, sinPhi, cosPhi, fit_a, fit_b, IBI_current_ms, IBI_smoothed_ms, used_smoothed_ibi, ")
                .append("beat_sample_count, beat_min, beat_max, beat_range, beat_std, systole_ratio, diastole_ratio, ")
                .append("SBP_raw, DBP_raw, SBP_base, DBP_base, SBP_correction, DBP_correction, SBP_attempt_final, DBP_attempt_final, ")
                .append("constraint_applied, clamp_applied, feature_clamp_applied, output_valid, feature_clamp_reason, reject_reason, ")
                .append("M2_SBP_ALPHA0, M2_SBP_ALPHA1, M2_SBP_ALPHA2, M2_SBP_ALPHA3, M2_SBP_ALPHA4, M2_SBP_ALPHA5, ")
                .append("M2_DBP_BETA0, M2_DBP_BETA1, M2_DBP_BETA2, M2_DBP_BETA3, M2_DBP_BETA4, M2_DBP_BETA5, ")
                .append("M2_SBP_BASE_C0, M2_SBP_BASE_C1, M2_SBP_BASE_C2, M2_SBP_BASE_C3, M2_SBP_BASE_C4, ")
                .append("M2_DBP_BASE_D0, M2_DBP_BASE_D1, M2_DBP_BASE_D2, M2_DBP_BASE_D3, M2_DBP_BASE_D4, ")
                .append("M2_SBP_CORR_G0, M2_SBP_CORR_G1, ")
                .append("M2_DBP_CORR_H0, M2_DBP_CORR_H1, ")
                .append("M2_SBP_term_intercept, M2_SBP_term_A, M2_SBP_term_HR, M2_SBP_term_V2P_relTTP, M2_SBP_term_P2V_relTTP, M2_SBP_term_E, ")
                .append("M2_DBP_term_intercept, M2_DBP_term_A, M2_DBP_term_HR, M2_DBP_term_V2P_relTTP, M2_DBP_term_P2V_relTTP, M2_DBP_term_E, ")
                .append("MAP_raw, PP_raw, MAP_smoothed, PP_smoothed, MAP_calibrated, PP_calibrated, SBP_smoothed, DBP_smoothed, SBP_calibrated, DBP_calibrated, postprocess_applied, POST_map_a, POST_map_b, POST_pp_a, POST_pp_b, POST_alpha_map, POST_alpha_pp, ");
        CsvFormatUtils.appendVariantHeader(csvContent, SinBPDistortionComparison.METHOD_E_ONLY, SinBPDistortionComparison.E_ONLY_LABELS);
        csvContent.append(", ");
        CsvFormatUtils.appendVariantHeader(csvContent, SinBPDistortionComparison.METHOD_E2, SinBPDistortionComparison.E2_LABELS);
        csvContent.append(", ");
        CsvFormatUtils.appendVariantHeader(csvContent, SinBPDistortionComparison.METHOD_LOCAL_A, SinBPDistortionComparison.LOCAL_A_LABELS);
        csvContent.append("\n");

        int maxSize = recTrainingTs.size();
        for (int i = 0; i < maxSize; i++) {
            BPPostProcessor.Result postResult = BPPostprocessReplay.getResult(postResults, i);
            // 開始時点からの経過時間（秒）を計算
            double elapsedSeconds = (recordingStartTime > 0) ?
                (recTrainingTs.get(i) - recordingStartTime) / 1000.0 : 0.0;

            double m2A = i < recM2_A.size() ? recM2_A.get(i) : 0.0;
            double m2Hr = i < recM2_HR.size() ? recM2_HR.get(i) : 0.0;
            double m2V2p = i < recM2_V2P_relTTP.size() ? recM2_V2P_relTTP.get(i) : 0.0;
            double m2P2v = i < recM2_P2V_relTTP.size() ? recM2_P2V_relTTP.get(i) : 0.0;
            double m2E = i < recM2_E.size() ? recM2_E.get(i) : 0.0;
            double m2Stiffness = i < recM2_Stiffness.size() ? recM2_Stiffness.get(i) : 0.0;
            double m2Sbp = i < recM2_SBP.size() ? recM2_SBP.get(i) : 0.0;
            double m2Dbp = i < recM2_DBP.size() ? recM2_DBP.get(i) : 0.0;
            double m2Mean = i < recM2_Mean.size() ? recM2_Mean.get(i) : 0.0;
            double m2Phi = i < recM2_Phi.size() ? recM2_Phi.get(i) : 0.0;
            double m2SinPhi = i < recM2_SinPhi.size() ? recM2_SinPhi.get(i) : 0.0;
            double m2CosPhi = i < recM2_CosPhi.size() ? recM2_CosPhi.get(i) : 1.0;
            double m2FitA = i < recM2_FitA.size() ? recM2_FitA.get(i) : 0.0;
            double m2FitB = i < recM2_FitB.size() ? recM2_FitB.get(i) : 0.0;
            double m2IbiCurrent = i < recM2_IbiCurrent.size() ? recM2_IbiCurrent.get(i) : 0.0;
            double m2SmoothedIbi = i < recM2_SmoothedIbi.size() ? recM2_SmoothedIbi.get(i) : 0.0;
            int m2UsedSmoothedIbi = i < recM2_UsedSmoothedIbi.size() ? recM2_UsedSmoothedIbi.get(i) : 0;
            double m2AUsed = i < recM2_A_Used.size() ? recM2_A_Used.get(i) : m2A;
            double m2HrUsed = i < recM2_HR_Used.size() ? recM2_HR_Used.get(i) : m2Hr;
            double m2V2pUsed = i < recM2_V2P_relTTP_Used.size() ? recM2_V2P_relTTP_Used.get(i) : m2V2p;
            double m2P2vUsed = i < recM2_P2V_relTTP_Used.size() ? recM2_P2V_relTTP_Used.get(i) : m2P2v;
            double m2EUsed = i < recM2_E_Used.size() ? recM2_E_Used.get(i) : m2E;
            double m2StiffnessUsed = i < recM2_Stiffness_Used.size() ? recM2_Stiffness_Used.get(i) : m2Stiffness;
            int m2BeatSampleCount = i < recM2_BeatSampleCount.size() ? recM2_BeatSampleCount.get(i) : 0;
            double m2BeatMin = i < recM2_BeatMin.size() ? recM2_BeatMin.get(i) : 0.0;
            double m2BeatMax = i < recM2_BeatMax.size() ? recM2_BeatMax.get(i) : 0.0;
            double m2BeatRange = i < recM2_BeatRange.size() ? recM2_BeatRange.get(i) : 0.0;
            double m2BeatStd = i < recM2_BeatStd.size() ? recM2_BeatStd.get(i) : 0.0;
            double m2SystoleRatio = i < recM2_SystoleRatio.size() ? recM2_SystoleRatio.get(i) : 0.0;
            double m2DiastoleRatio = i < recM2_DiastoleRatio.size() ? recM2_DiastoleRatio.get(i) : 0.0;
            double m2SbpRaw = i < recM2_SBP_Raw.size() ? recM2_SBP_Raw.get(i) : 0.0;
            double m2DbpRaw = i < recM2_DBP_Raw.size() ? recM2_DBP_Raw.get(i) : 0.0;
            double m2SbpBase = i < recM2_SBP_Base.size() ? recM2_SBP_Base.get(i) : 0.0;
            double m2DbpBase = i < recM2_DBP_Base.size() ? recM2_DBP_Base.get(i) : 0.0;
            double m2SbpCorrection = i < recM2_SBP_Correction.size() ? recM2_SBP_Correction.get(i) : 0.0;
            double m2DbpCorrection = i < recM2_DBP_Correction.size() ? recM2_DBP_Correction.get(i) : 0.0;
            double m2SbpAttemptFinal = i < recM2_SBP_AttemptFinal.size() ? recM2_SBP_AttemptFinal.get(i) : 0.0;
            double m2DbpAttemptFinal = i < recM2_DBP_AttemptFinal.size() ? recM2_DBP_AttemptFinal.get(i) : 0.0;
            int m2ConstraintApplied = i < recM2_ConstraintApplied.size() ? recM2_ConstraintApplied.get(i) : 0;
            int m2ClampApplied = i < recM2_ClampApplied.size() ? recM2_ClampApplied.get(i) : 0;
            int m2FeatureClampApplied = i < recM2_FeatureClampApplied.size() ? recM2_FeatureClampApplied.get(i) : 0;
            int m2OutputValid = i < recM2_OutputValid.size() ? recM2_OutputValid.get(i) : 0;
            String m2FeatureClampReason = i < recM2_FeatureClampReason.size() ? recM2_FeatureClampReason.get(i) : "missing";
            String m2RejectReason = i < recM2_RejectReason.size() ? recM2_RejectReason.get(i) : "missing";
            double[] m2Features = new double[] { m2AUsed, m2HrUsed, m2V2pUsed, m2P2vUsed, m2EUsed };
            double[] m2SbpTerms = CsvFormatUtils.computeLinearTerms(
                    m2SbpCoefficients[0], Arrays.copyOfRange(m2SbpCoefficients, 1, m2SbpCoefficients.length), m2Features);
            double[] m2DbpTerms = CsvFormatUtils.computeLinearTerms(
                    m2DbpCoefficients[0], Arrays.copyOfRange(m2DbpCoefficients, 1, m2DbpCoefficients.length), m2Features);
            SinBPDistortionComparison.VariantResult m2EOnlyVariant =
                    SinBPDistortionComparison.estimateEOnly(m2A, m2Hr, m2V2p, m2P2v, m2E);
            SinBPDistortionComparison.VariantResult m2E2Variant =
                    SinBPDistortionComparison.estimateE2(m2A, m2Hr, m2V2p, m2P2v, m2E);
            SinBPDistortionComparison.VariantResult m2LocalAVariant =
                    SinBPDistortionComparison.estimateLocalA(m2BeatRange, m2Hr, m2V2p, m2P2v, m2E);
            BPPostProcessor.Result m2EOnlyPostResult =
                    CsvFormatUtils.buildVariantPostprocessResult(eOnlyPostProcessor, m2EOnlyVariant);
            BPPostProcessor.Result m2E2PostResult =
                    CsvFormatUtils.buildVariantPostprocessResult(e2PostProcessor, m2E2Variant);
            BPPostProcessor.Result m2LocalAPostResult =
                    CsvFormatUtils.buildVariantPostprocessResult(localAPostProcessor, m2LocalAVariant);

            csvContent.append(String.format(Locale.getDefault(), "%.3f", elapsedSeconds)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2A)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2Hr)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2V2p)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2P2v)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2E)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2Stiffness)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2AUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2HrUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2V2pUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2P2vUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2EUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2StiffnessUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2Sbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2Dbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2Sbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2Dbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2Mean)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2Phi)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2SinPhi)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2CosPhi)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2FitA)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2FitB)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2IbiCurrent)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2SmoothedIbi)).append(", ")
                    .append(m2UsedSmoothedIbi).append(", ")
                    .append(m2BeatSampleCount).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2BeatMin)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2BeatMax)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2BeatRange)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2BeatStd)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2SystoleRatio)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2DiastoleRatio)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2SbpRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2DbpRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2SbpBase)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2DbpBase)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2SbpCorrection)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2DbpCorrection)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2SbpAttemptFinal)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2DbpAttemptFinal)).append(", ")
                    .append(m2ConstraintApplied).append(", ")
                    .append(m2ClampApplied).append(", ")
                    .append(m2FeatureClampApplied).append(", ")
                    .append(m2OutputValid).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(m2FeatureClampReason)).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(m2RejectReason)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2SbpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2DbpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2SbpBaseCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2DbpBaseCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2SbpCorrectionCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2DbpCorrectionCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatValues(m2SbpTerms)).append(", ")
                    .append(CsvFormatUtils.formatValues(m2DbpTerms)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.mapRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.ppRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.mapSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.ppSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.mapCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", postResult.ppCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.sbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.dbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.sbpCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", postResult.dbpCalibrated)).append(", ")
                    .append(postResult.postprocessApplied).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[0])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[1])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[2])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", postCoefficients[3])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaMap())).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaPp())).append(", ");
            CsvFormatUtils.appendVariantValues(csvContent, m2EOnlyVariant, m2EOnlyPostResult, postCoefficients);
            csvContent.append(", ");
            CsvFormatUtils.appendVariantValues(csvContent, m2E2Variant, m2E2PostResult, postCoefficients);
            csvContent.append(", ");
            CsvFormatUtils.appendVariantValues(csvContent, m2LocalAVariant, m2LocalAPostResult, postCoefficients);
            csvContent
                    .append("\n");
        }

        try (FileWriter writer = new FileWriter(csvFile)) {
            writer.write(csvContent.toString());
            toast.accept("SinBP(D)データ 保存完了");
        } catch (IOException e) {
            e.printStackTrace();
            toast.accept("SinBP(D)データ 保存失敗");
        }

        // PCにも保存（mode-1の場合）
        saveToPCIfConnected(name, name + "_SinBP_D.csv", csvContent.toString(), isMode1);
    }

    // ===== 学習用CSV保存（BP_Analysis用、後方互換性のため残す） =====
    private RealtimeBaselineReplay.ResultSet buildRealtimeBaselineResults(
            List<BPPostProcessor.Result> m1PostResults,
            List<BPPostProcessor.Result> m2PostResults,
            List<BPPostProcessor.Result> m3PostResults,
            double[] m1SbpCoefficients,
            double[] m1DbpCoefficients,
            double[] m2SbpCoefficients,
            double[] m2DbpCoefficients,
            double[] m3SbpCoefficients,
            double[] m3DbpCoefficients) {
        int size = recTrainingTs.size();
        List<SinBPDistortionComparison.VariantResult> eOnlyVariants = new ArrayList<>(size);
        List<SinBPDistortionComparison.VariantResult> e2Variants = new ArrayList<>(size);
        List<SinBPDistortionComparison.VariantResult> localAVariants = new ArrayList<>(size);

        for (int i = 0; i < size; i++) {
            double m2A = doubleAt(recM2_A, i, 0.0);
            double m2Hr = doubleAt(recM2_HR, i, 0.0);
            double m2V2p = doubleAt(recM2_V2P_relTTP, i, 0.0);
            double m2P2v = doubleAt(recM2_P2V_relTTP, i, 0.0);
            double m2E = doubleAt(recM2_E, i, 0.0);
            double m2BeatRange = doubleAt(recM2_BeatRange, i, 0.0);
            eOnlyVariants.add(SinBPDistortionComparison.estimateEOnly(m2A, m2Hr, m2V2p, m2P2v, m2E));
            e2Variants.add(SinBPDistortionComparison.estimateE2(m2A, m2Hr, m2V2p, m2P2v, m2E));
            localAVariants.add(SinBPDistortionComparison.estimateLocalA(m2BeatRange, m2Hr, m2V2p, m2P2v, m2E));
        }

        List<BPPostProcessor.Result> eOnlyPostResults = buildVariantPostResults(eOnlyVariants);
        List<BPPostProcessor.Result> e2PostResults = buildVariantPostResults(e2Variants);
        List<BPPostProcessor.Result> localAPostResults = buildVariantPostResults(localAVariants);

        List<RealtimeBaselineReplay.Row> rows = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            RealtimeBaselineReplay.Row row = new RealtimeBaselineReplay.Row()
                    .setStatus("RTBP", intAt(recM1_OutputValid, i, 0), stringAt(recM1_RejectReason, i, "missing"))
                    .setStatus("SinBP_D", intAt(recM2_OutputValid, i, 0), stringAt(recM2_RejectReason, i, "missing"))
                    .setStatus("SinBP_M", intAt(recM3_OutputValid, i, 0), stringAt(recM3_RejectReason, i, "missing"));

            double m1A = doubleAt(recM1_A, i, 0.0);
            double m1Hr = doubleAt(recM1_HR, i, 0.0);
            double m1V2p = doubleAt(recM1_V2P_relTTP, i, 0.0);
            double m1P2v = doubleAt(recM1_P2V_relTTP, i, 0.0);
            double m1Sbp = doubleAt(recM1_SBP, i, 0.0);
            double m1Dbp = doubleAt(recM1_DBP, i, 0.0);
            double m1AUsed = doubleAt(recM1_A_Used, i, m1A);
            double m1HrUsed = doubleAt(recM1_HR_Used, i, m1Hr);
            double m1V2pUsed = doubleAt(recM1_V2P_relTTP_Used, i, m1V2p);
            double m1P2vUsed = doubleAt(recM1_P2V_relTTP_Used, i, m1P2v);
            double m1SbpRaw = doubleAt(recM1_SBP_Raw, i, 0.0);
            double m1DbpRaw = doubleAt(recM1_DBP_Raw, i, 0.0);
            double[] m1Features = new double[] {m1AUsed, m1HrUsed, m1V2pUsed, m1P2vUsed};
            putCoreBp(row, "M1", m1Sbp, m1Dbp, m1SbpRaw, m1DbpRaw, BPPostprocessReplay.getResult(m1PostResults, i));
            row.put("M1_A", m1A)
                    .put("M1_A_used", m1AUsed)
                    .put("M1_HR", m1Hr)
                    .put("M1_HR_used", m1HrUsed)
                    .put("M1_V2P_relTTP", m1V2p)
                    .put("M1_V2P_relTTP_used", m1V2pUsed)
                    .put("M1_P2V_relTTP", m1P2v)
                    .put("M1_P2V_relTTP_used", m1P2vUsed);
            putTerms(row, "M1_SBP_term_", new String[] {"intercept", "A", "HR", "V2P_relTTP", "P2V_relTTP"},
                    CsvFormatUtils.computeLinearTerms(m1SbpCoefficients[0], Arrays.copyOfRange(m1SbpCoefficients, 1, m1SbpCoefficients.length), m1Features));
            putTerms(row, "M1_DBP_term_", new String[] {"intercept", "A", "HR", "V2P_relTTP", "P2V_relTTP"},
                    CsvFormatUtils.computeLinearTerms(m1DbpCoefficients[0], Arrays.copyOfRange(m1DbpCoefficients, 1, m1DbpCoefficients.length), m1Features));

            double m2A = doubleAt(recM2_A, i, 0.0);
            double m2Hr = doubleAt(recM2_HR, i, 0.0);
            double m2V2p = doubleAt(recM2_V2P_relTTP, i, 0.0);
            double m2P2v = doubleAt(recM2_P2V_relTTP, i, 0.0);
            double m2E = doubleAt(recM2_E, i, 0.0);
            double m2Stiffness = doubleAt(recM2_Stiffness, i, 0.0);
            double m2Sbp = doubleAt(recM2_SBP, i, 0.0);
            double m2Dbp = doubleAt(recM2_DBP, i, 0.0);
            double m2AUsed = doubleAt(recM2_A_Used, i, m2A);
            double m2HrUsed = doubleAt(recM2_HR_Used, i, m2Hr);
            double m2V2pUsed = doubleAt(recM2_V2P_relTTP_Used, i, m2V2p);
            double m2P2vUsed = doubleAt(recM2_P2V_relTTP_Used, i, m2P2v);
            double m2EUsed = doubleAt(recM2_E_Used, i, m2E);
            double m2StiffnessUsed = doubleAt(recM2_Stiffness_Used, i, m2Stiffness);
            double m2SbpRaw = doubleAt(recM2_SBP_Raw, i, 0.0);
            double m2DbpRaw = doubleAt(recM2_DBP_Raw, i, 0.0);
            double[] m2Features = new double[] {m2AUsed, m2HrUsed, m2V2pUsed, m2P2vUsed, m2EUsed};
            putCoreBp(row, "M2", m2Sbp, m2Dbp, m2SbpRaw, m2DbpRaw, BPPostprocessReplay.getResult(m2PostResults, i));
            row.put("M2_A", m2A)
                    .put("M2_A_used", m2AUsed)
                    .put("M2_HR", m2Hr)
                    .put("M2_HR_used", m2HrUsed)
                    .put("M2_V2P_relTTP", m2V2p)
                    .put("M2_V2P_relTTP_used", m2V2pUsed)
                    .put("M2_P2V_relTTP", m2P2v)
                    .put("M2_P2V_relTTP_used", m2P2vUsed)
                    .put("M2_E", m2E)
                    .put("M2_E_used", m2EUsed)
                    .put("M2_Stiffness", m2Stiffness)
                    .put("M2_Stiffness_used", m2StiffnessUsed)
                    .put("M2_Mean", doubleAt(recM2_Mean, i, 0.0))
                    .put("M2_Phi", doubleAt(recM2_Phi, i, 0.0))
                    .put("M2_sinPhi", doubleAt(recM2_SinPhi, i, 0.0))
                    .put("M2_cosPhi", doubleAt(recM2_CosPhi, i, 1.0))
                    .put("M2_beat_range", doubleAt(recM2_BeatRange, i, 0.0))
                    .put("M2_beat_std", doubleAt(recM2_BeatStd, i, 0.0))
                    .put("M2_systole_ratio", doubleAt(recM2_SystoleRatio, i, 0.0))
                    .put("M2_diastole_ratio", doubleAt(recM2_DiastoleRatio, i, 0.0));
            putTerms(row, "M2_SBP_term_", new String[] {"intercept", "A", "HR", "V2P_relTTP", "P2V_relTTP", "E"},
                    CsvFormatUtils.computeLinearTerms(m2SbpCoefficients[0], Arrays.copyOfRange(m2SbpCoefficients, 1, m2SbpCoefficients.length), m2Features));
            putTerms(row, "M2_DBP_term_", new String[] {"intercept", "A", "HR", "V2P_relTTP", "P2V_relTTP", "E"},
                    CsvFormatUtils.computeLinearTerms(m2DbpCoefficients[0], Arrays.copyOfRange(m2DbpCoefficients, 1, m2DbpCoefficients.length), m2Features));

            putVariant(row, SinBPDistortionComparison.METHOD_E_ONLY, eOnlyVariants.get(i), BPPostprocessReplay.getResult(eOnlyPostResults, i));
            putVariant(row, SinBPDistortionComparison.METHOD_E2, e2Variants.get(i), BPPostprocessReplay.getResult(e2PostResults, i));
            putVariant(row, SinBPDistortionComparison.METHOD_LOCAL_A, localAVariants.get(i), BPPostprocessReplay.getResult(localAPostResults, i));

            double m3A = doubleAt(recM3_A, i, 0.0);
            double m3Hr = doubleAt(recM3_HR, i, 0.0);
            double m3Mean = doubleAt(recM3_Mean, i, 0.0);
            double m3Sbp = doubleAt(recM3_SBP, i, 0.0);
            double m3Dbp = doubleAt(recM3_DBP, i, 0.0);
            double m3AUsed = doubleAt(recM3_A_Used, i, m3A);
            double m3HrUsed = doubleAt(recM3_HR_Used, i, m3Hr);
            double m3MeanUsed = doubleAt(recM3_Mean_Used, i, m3Mean);
            double m3SinPhi = doubleAt(recM3_SinPhi, i, 0.0);
            double m3CosPhi = doubleAt(recM3_CosPhi, i, 1.0);
            double m3SinPhiUsed = doubleAt(recM3_SinPhi_Used, i, m3SinPhi);
            double m3CosPhiUsed = doubleAt(recM3_CosPhi_Used, i, m3CosPhi);
            double m3SbpRaw = doubleAt(recM3_SBP_Raw, i, 0.0);
            double m3DbpRaw = doubleAt(recM3_DBP_Raw, i, 0.0);
            double[] m3Features = new double[] {m3AUsed, m3HrUsed, m3MeanUsed, m3SinPhiUsed, m3CosPhiUsed};
            putCoreBp(row, "M3", m3Sbp, m3Dbp, m3SbpRaw, m3DbpRaw, BPPostprocessReplay.getResult(m3PostResults, i));
            row.put("M3_A", m3A)
                    .put("M3_A_used", m3AUsed)
                    .put("M3_HR", m3Hr)
                    .put("M3_HR_used", m3HrUsed)
                    .put("M3_Mean", m3Mean)
                    .put("M3_Mean_used", m3MeanUsed)
                    .put("M3_Phi", doubleAt(recM3_Phi, i, 0.0))
                    .put("M3_sinPhi", m3SinPhi)
                    .put("M3_sinPhi_used", m3SinPhiUsed)
                    .put("M3_cosPhi", m3CosPhi)
                    .put("M3_cosPhi_used", m3CosPhiUsed)
                    .put("M3_beat_range", doubleAt(recM3_BeatRange, i, 0.0))
                    .put("M3_beat_std", doubleAt(recM3_BeatStd, i, 0.0))
                    .put("M3_fit_rmse", doubleAt(recM3_FitRMSE, i, 0.0))
                    .put("M3_systole_ratio", doubleAt(recM3_SystoleRatio, i, 0.0))
                    .put("M3_diastole_ratio", doubleAt(recM3_DiastoleRatio, i, 0.0));
            putTerms(row, "M3_SBP_term_", new String[] {"intercept", "A", "HR", "Mean", "sinPhi", "cosPhi"},
                    CsvFormatUtils.computeLinearTerms(m3SbpCoefficients[0], Arrays.copyOfRange(m3SbpCoefficients, 1, m3SbpCoefficients.length), m3Features));
            putTerms(row, "M3_DBP_term_", new String[] {"intercept", "A", "HR", "Mean", "sinPhi", "cosPhi"},
                    CsvFormatUtils.computeLinearTerms(m3DbpCoefficients[0], Arrays.copyOfRange(m3DbpCoefficients, 1, m3DbpCoefficients.length), m3Features));

            rows.add(row);
        }

        return RealtimeBaselineReplay.compute(ctx, rows);
    }

    private List<BPPostProcessor.Result> buildVariantPostResults(List<SinBPDistortionComparison.VariantResult> variants) {
        List<Double> sbp = new ArrayList<>(variants.size());
        List<Double> dbp = new ArrayList<>(variants.size());
        List<Integer> valid = new ArrayList<>(variants.size());
        List<String> reject = new ArrayList<>(variants.size());
        for (SinBPDistortionComparison.VariantResult variant : variants) {
            sbp.add(variant.sbp);
            dbp.add(variant.dbp);
            valid.add(variant.outputValid);
            reject.add(variant.rejectReason);
        }
        return BPPostprocessReplay.buildSeries(BPPostProcessor.Method.SIN_BP_D, variants.size(), sbp, dbp, valid, reject);
    }

    private static void putCoreBp(
            RealtimeBaselineReplay.Row row,
            String prefix,
            double sbp,
            double dbp,
            double sbpRaw,
            double dbpRaw,
            BPPostProcessor.Result postResult) {
        row.put(prefix + "_SBP", sbp)
                .put(prefix + "_DBP", dbp)
                .put(prefix + "_SBP_process", sbp)
                .put(prefix + "_DBP_process", dbp)
                .put(prefix + "_SBP_raw", sbpRaw)
                .put(prefix + "_DBP_raw", dbpRaw)
                .put(prefix + "_MAP_raw", postResult.mapRaw)
                .put(prefix + "_PP_raw", postResult.ppRaw)
                .put(prefix + "_MAP_smoothed", postResult.mapSmoothed)
                .put(prefix + "_PP_smoothed", postResult.ppSmoothed)
                .put(prefix + "_MAP_calibrated", postResult.mapCalibrated)
                .put(prefix + "_PP_calibrated", postResult.ppCalibrated)
                .put(prefix + "_SBP_smoothed", postResult.sbpSmoothed)
                .put(prefix + "_DBP_smoothed", postResult.dbpSmoothed)
                .put(prefix + "_SBP_calibrated", postResult.sbpCalibrated)
                .put(prefix + "_DBP_calibrated", postResult.dbpCalibrated);
    }

    private static void putVariant(
            RealtimeBaselineReplay.Row row,
            String prefix,
            SinBPDistortionComparison.VariantResult variant,
            BPPostProcessor.Result postResult) {
        putCoreBp(row, prefix, variant.sbp, variant.dbp, variant.rawSbp, variant.rawDbp, postResult);
        row.put(prefix + "_SBP_base", variant.baseSbp)
                .put(prefix + "_DBP_base", variant.baseDbp)
                .put(prefix + "_SBP_correction", variant.sbpCorrection)
                .put(prefix + "_DBP_correction", variant.dbpCorrection)
                .put(prefix + "_A_used", variant.amplitudeUsed)
                .put(prefix + "_E_used", variant.distortionUsed)
                .put(prefix + "_Stiffness_used", variant.stiffnessUsed);
        putTerms(row, prefix + "_SBP_term_", variant.featureLabels, variant.sbpTerms);
        putTerms(row, prefix + "_DBP_term_", variant.featureLabels, variant.dbpTerms);
    }

    private static void putTerms(
            RealtimeBaselineReplay.Row row,
            String prefix,
            String[] labels,
            double[] terms) {
        for (int i = 0; i < labels.length && i < terms.length; i++) {
            row.put(prefix + labels[i], terms[i]);
        }
    }

    private static double doubleAt(List<Double> values, int index, double fallback) {
        if (values == null || index < 0 || index >= values.size()) {
            return fallback;
        }
        Double value = values.get(index);
        return value != null && Double.isFinite(value) ? value : fallback;
    }

    private static int intAt(List<Integer> values, int index, int fallback) {
        if (values == null || index < 0 || index >= values.size()) {
            return fallback;
        }
        Integer value = values.get(index);
        return value == null ? fallback : value;
    }

    private static String stringAt(List<String> values, int index, String fallback) {
        if (values == null || index < 0 || index >= values.size()) {
            return fallback;
        }
        String value = values.get(index);
        return value == null ? fallback : value;
    }

    void saveTrainingDataToCsv(String name, boolean isMode1, boolean showToast,
                               ExportState state) throws IOException {
        File downloadFolder = downloads;
        File csvFile = new File(downloadFolder, name + "_Training_Data.csv");
        double[] m1MapCoefficients = RealtimeMapPpModels.getRtbpMapCoefficients();
        double[] m1PpCoefficients = RealtimeMapPpModels.getRtbpPpCoefficients();
        double[] m1SbpCoefficients = RealtimeBP.getSbpCoefficients();
        double[] m1DbpCoefficients = RealtimeBP.getDbpCoefficients();
        double[] m2MapCoefficients = RealtimeMapPpModels.getSinBpDCombinedMapCoefficients();
        double[] m2PpCoefficients = RealtimeMapPpModels.getSinBpDCombinedPpCoefficients();
        double[] m2SbpCoefficients = SinBPDistortion.getSbpCoefficients();
        double[] m2DbpCoefficients = SinBPDistortion.getDbpCoefficients();
        double[] m2SbpBaseCoefficients = SinBPDistortion.getSbpBaseCoefficients();
        double[] m2DbpBaseCoefficients = SinBPDistortion.getDbpBaseCoefficients();
        double[] m2SbpCorrectionCoefficients = SinBPDistortion.getSbpCorrectionCoefficients();
        double[] m2DbpCorrectionCoefficients = SinBPDistortion.getDbpCorrectionCoefficients();
        double[] m3MapCoefficients = RealtimeMapPpModels.getSinBpMMapCoefficients();
        double[] m3PpCoefficients = RealtimeMapPpModels.getSinBpMPpCoefficients();
        double[] m3SbpCoefficients = SinBPModel.getSbpCoefficients();
        double[] m3DbpCoefficients = SinBPModel.getDbpCoefficients();
        List<BPPostProcessor.Result> m1PostResults = BPPostprocessReplay.buildSeries(
                BPPostProcessor.Method.RTBP,
                recTrainingTs.size(),
                recM1_SBP,
                recM1_DBP,
                recM1_OutputValid,
                recM1_RejectReason);
        List<BPPostProcessor.Result> m2PostResults = BPPostprocessReplay.buildSeries(
                BPPostProcessor.Method.SIN_BP_D,
                recTrainingTs.size(),
                recM2_SBP,
                recM2_DBP,
                recM2_OutputValid,
                recM2_RejectReason);
        List<BPPostProcessor.Result> m3PostResults = BPPostprocessReplay.buildSeries(
                BPPostProcessor.Method.SIN_BP_M,
                recTrainingTs.size(),
                recM3_SBP,
                recM3_DBP,
                recM3_OutputValid,
                recM3_RejectReason);
        double[] m1PostCoefficients = BPPostProcessor.getCalibrationCoefficients(BPPostProcessor.Method.RTBP);
        double[] m2PostCoefficients = BPPostProcessor.getCalibrationCoefficients(BPPostProcessor.Method.SIN_BP_D);
        double[] m3PostCoefficients = BPPostProcessor.getCalibrationCoefficients(BPPostProcessor.Method.SIN_BP_M);
        BPPostProcessor eOnlyPostProcessor = new BPPostProcessor(BPPostProcessor.Method.SIN_BP_D);
        BPPostProcessor e2PostProcessor = new BPPostProcessor(BPPostProcessor.Method.SIN_BP_D);
        BPPostProcessor localAPostProcessor = new BPPostProcessor(BPPostProcessor.Method.SIN_BP_D);
        RealtimeBaselineReplay.ResultSet baselineResults = buildRealtimeBaselineResults(
                m1PostResults,
                m2PostResults,
                m3PostResults,
                m1SbpCoefficients,
                m1DbpCoefficients,
                m2SbpCoefficients,
                m2DbpCoefficients,
                m3SbpCoefficients,
                m3DbpCoefficients);

        // 学習用データが空でも、解析パイプラインが欠損ではなく空セッションと判断できるよう
        // ヘッダだけは必ず保存しておく。
        if (recTrainingTs.isEmpty()) {
            if (showToast) {
                toast.accept("学習用データは空ですがヘッダ付きで保存します");
            }
        }

        StringBuilder csvContent = new StringBuilder();
        csvContent.append("session_id, subject_id, session_number, mode, beat_index, timestamp, timestamp_ms, wall_time_iso, 経過時間_秒, app_version, coefficient_version, ISO, exposure_time_ns, white_balance_mode, focus_distance, f_number, aperture, sensor_sensitivity, color_temperature, fps, is_valid_beat, artifact_flag, ref_SBP, ref_DBP, ")
                .append("M1_A, M1_HR, M1_V2P_relTTP, M1_P2V_relTTP, M1_SBP, M1_DBP, M1_SBP_process, M1_DBP_process, ")
                .append("M1_IBI_input_ms, M1_IBI_smoothed_ms, M1_used_smoothed_ibi, M1_A_used, M1_HR_used, M1_V2P_relTTP_used, M1_P2V_relTTP_used, M1_SBP_raw, M1_DBP_raw, M1_clamp_applied, M1_feature_clamp_applied, M1_output_valid, M1_feature_clamp_reason, M1_reject_reason, M1_MAP_raw, M1_PP_raw, M1_MAP_smoothed, M1_PP_smoothed, M1_MAP_calibrated, M1_PP_calibrated, M1_SBP_smoothed, M1_DBP_smoothed, M1_SBP_calibrated, M1_DBP_calibrated, M1_postprocess_applied, M1_POST_map_a, M1_POST_map_b, M1_POST_pp_a, M1_POST_pp_b, M1_POST_alpha_map, M1_POST_alpha_pp, ")
                .append("M1_SBP_C0, M1_SBP_C1, M1_SBP_C2, M1_SBP_C3, M1_SBP_C4, M1_DBP_D0, M1_DBP_D1, M1_DBP_D2, M1_DBP_D3, M1_DBP_D4, ")
                .append("M1_SBP_term_intercept, M1_SBP_term_A, M1_SBP_term_HR, M1_SBP_term_V2P_relTTP, M1_SBP_term_P2V_relTTP, ")
                .append("M1_DBP_term_intercept, M1_DBP_term_A, M1_DBP_term_HR, M1_DBP_term_V2P_relTTP, M1_DBP_term_P2V_relTTP, ")
                .append("M1_MAP_coef_intercept, M1_MAP_coef_A, M1_MAP_coef_HR, M1_MAP_coef_V2P_relTTP, M1_MAP_coef_P2V_relTTP, ")
                .append("M1_PP_coef_intercept, M1_PP_coef_A, M1_PP_coef_HR, M1_PP_coef_V2P_relTTP, M1_PP_coef_P2V_relTTP, ")
                .append("M1_MAP_term_intercept, M1_MAP_term_A, M1_MAP_term_HR, M1_MAP_term_V2P_relTTP, M1_MAP_term_P2V_relTTP, ")
                .append("M1_PP_term_intercept, M1_PP_term_A, M1_PP_term_HR, M1_PP_term_V2P_relTTP, M1_PP_term_P2V_relTTP, ")
                .append("M2_A, M2_HR, M2_V2P_relTTP, M2_P2V_relTTP, M2_E, M2_Stiffness, M2_SBP, M2_DBP, M2_SBP_process, M2_DBP_process, ")
                .append("M2_Mean, M2_Phi, M2_sinPhi, M2_cosPhi, M2_fit_a, M2_fit_b, M2_IBI_current_ms, M2_IBI_smoothed_ms, M2_used_smoothed_ibi, ")
                .append("M2_A_used, M2_HR_used, M2_V2P_relTTP_used, M2_P2V_relTTP_used, M2_E_used, M2_Stiffness_used, ")
                .append("M2_beat_sample_count, M2_beat_min, M2_beat_max, M2_beat_range, M2_beat_std, M2_systole_ratio, M2_diastole_ratio, ")
                .append("M2_SBP_raw, M2_DBP_raw, M2_SBP_base, M2_DBP_base, M2_SBP_correction, M2_DBP_correction, M2_SBP_attempt_final, M2_DBP_attempt_final, M2_constraint_applied, M2_clamp_applied, M2_feature_clamp_applied, M2_output_valid, M2_feature_clamp_reason, M2_reject_reason, M2_MAP_raw, M2_PP_raw, M2_MAP_smoothed, M2_PP_smoothed, M2_MAP_calibrated, M2_PP_calibrated, M2_SBP_smoothed, M2_DBP_smoothed, M2_SBP_calibrated, M2_DBP_calibrated, M2_postprocess_applied, M2_POST_map_a, M2_POST_map_b, M2_POST_pp_a, M2_POST_pp_b, M2_POST_alpha_map, M2_POST_alpha_pp, ")
                .append("M2_SBP_ALPHA0, M2_SBP_ALPHA1, M2_SBP_ALPHA2, M2_SBP_ALPHA3, M2_SBP_ALPHA4, M2_SBP_ALPHA5, ")
                .append("M2_DBP_BETA0, M2_DBP_BETA1, M2_DBP_BETA2, M2_DBP_BETA3, M2_DBP_BETA4, M2_DBP_BETA5, ")
                .append("M2_SBP_BASE_C0, M2_SBP_BASE_C1, M2_SBP_BASE_C2, M2_SBP_BASE_C3, M2_SBP_BASE_C4, ")
                .append("M2_DBP_BASE_D0, M2_DBP_BASE_D1, M2_DBP_BASE_D2, M2_DBP_BASE_D3, M2_DBP_BASE_D4, ")
                .append("M2_SBP_CORR_G0, M2_SBP_CORR_G1, ")
                .append("M2_DBP_CORR_H0, M2_DBP_CORR_H1, ")
                .append("M2_SBP_term_intercept, M2_SBP_term_A, M2_SBP_term_HR, M2_SBP_term_V2P_relTTP, M2_SBP_term_P2V_relTTP, M2_SBP_term_E, ")
                .append("M2_DBP_term_intercept, M2_DBP_term_A, M2_DBP_term_HR, M2_DBP_term_V2P_relTTP, M2_DBP_term_P2V_relTTP, M2_DBP_term_E, ")
                .append("M2_MAP_coef_intercept, M2_MAP_coef_A, M2_MAP_coef_HR, M2_MAP_coef_V2P_relTTP, M2_MAP_coef_P2V_relTTP, M2_MAP_coef_E, ")
                .append("M2_PP_coef_intercept, M2_PP_coef_A, M2_PP_coef_HR, M2_PP_coef_V2P_relTTP, M2_PP_coef_P2V_relTTP, M2_PP_coef_E, ")
                .append("M2_MAP_term_intercept, M2_MAP_term_A, M2_MAP_term_HR, M2_MAP_term_V2P_relTTP, M2_MAP_term_P2V_relTTP, M2_MAP_term_E, ")
                .append("M2_PP_term_intercept, M2_PP_term_A, M2_PP_term_HR, M2_PP_term_V2P_relTTP, M2_PP_term_P2V_relTTP, M2_PP_term_E, ");
        CsvFormatUtils.appendVariantHeader(csvContent, SinBPDistortionComparison.METHOD_E_ONLY, SinBPDistortionComparison.E_ONLY_LABELS);
        csvContent.append(", ");
        CsvFormatUtils.appendVariantHeader(csvContent, SinBPDistortionComparison.METHOD_E2, SinBPDistortionComparison.E2_LABELS);
        csvContent.append(", ");
        CsvFormatUtils.appendVariantHeader(csvContent, SinBPDistortionComparison.METHOD_LOCAL_A, SinBPDistortionComparison.LOCAL_A_LABELS);
        csvContent.append(", ")
                .append("M3_A, M3_HR, M3_Mean, M3_Phi, M3_SBP, M3_DBP, M3_SBP_process, M3_DBP_process, ")
                .append("M3_sinPhi, M3_cosPhi, M3_fit_a, M3_fit_b, M3_fit_rmse, M3_IBI_current_ms, M3_IBI_smoothed_ms, M3_used_smoothed_ibi, ")
                .append("M3_A_used, M3_HR_used, M3_Mean_used, M3_sinPhi_used, M3_cosPhi_used, ")
                .append("M3_beat_sample_count, M3_beat_min, M3_beat_max, M3_beat_range, M3_beat_std, M3_systole_ratio, M3_diastole_ratio, ")
                .append("M3_SBP_raw, M3_DBP_raw, M3_SBP_attempt_final, M3_DBP_attempt_final, M3_constraint_applied, M3_clamp_applied, M3_feature_clamp_applied, M3_output_valid, M3_feature_clamp_reason, M3_reject_reason, M3_MAP_raw, M3_PP_raw, M3_MAP_smoothed, M3_PP_smoothed, M3_MAP_calibrated, M3_PP_calibrated, M3_SBP_smoothed, M3_DBP_smoothed, M3_SBP_calibrated, M3_DBP_calibrated, M3_postprocess_applied, M3_POST_map_a, M3_POST_map_b, M3_POST_pp_a, M3_POST_pp_b, M3_POST_alpha_map, M3_POST_alpha_pp, ")
                .append("M3_SBP_ALPHA0, M3_SBP_ALPHA1, M3_SBP_ALPHA2, M3_SBP_ALPHA3, M3_SBP_ALPHA4, M3_SBP_ALPHA5, ")
                .append("M3_DBP_BETA0, M3_DBP_BETA1, M3_DBP_BETA2, M3_DBP_BETA3, M3_DBP_BETA4, M3_DBP_BETA5, ")
                .append("M3_SBP_term_intercept, M3_SBP_term_A, M3_SBP_term_HR, M3_SBP_term_Mean, M3_SBP_term_sinPhi, M3_SBP_term_cosPhi, ")
                .append("M3_DBP_term_intercept, M3_DBP_term_A, M3_DBP_term_HR, M3_DBP_term_Mean, M3_DBP_term_sinPhi, M3_DBP_term_cosPhi, ")
                .append("M3_MAP_coef_intercept, M3_MAP_coef_A, M3_MAP_coef_HR, M3_MAP_coef_Mean, M3_MAP_coef_sinPhi, M3_MAP_coef_cosPhi, ")
                .append("M3_PP_coef_intercept, M3_PP_coef_A, M3_PP_coef_HR, M3_PP_coef_Mean, M3_PP_coef_sinPhi, M3_PP_coef_cosPhi, ")
                .append("M3_MAP_term_intercept, M3_MAP_term_A, M3_MAP_term_HR, M3_MAP_term_Mean, M3_MAP_term_sinPhi, M3_MAP_term_cosPhi, ")
                .append("M3_PP_term_intercept, M3_PP_term_A, M3_PP_term_HR, M3_PP_term_Mean, M3_PP_term_sinPhi, M3_PP_term_cosPhi, ");
        RealtimeBaselineReplay.appendHeader(csvContent);
        csvContent.append(", contact_area_median, touch_pressure_median, Y_mean_median, U_mean_median, V_mean_median, phase, imu_vib_rms_on_median, imu_resonance_hz_on_median, vib_duty_in_beat\n");

        // 記録データを CSV に書き出し
        int maxSize = recTrainingTs.size();
        for (int i = 0; i < maxSize; i++) {
            // 開始時点からの経過時間（秒）を計算
            double elapsedSeconds = (recordingStartTime > 0) ?
                (recTrainingTs.get(i) - recordingStartTime) / 1000.0 : 0.0;
            long timestampMs = recTrainingTs.get(i);
            String wallTimeIso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.getDefault())
                    .format(new Date(timestampMs));
            double m1A = i < recM1_A.size() ? recM1_A.get(i) : 0.0;
            double m1Hr = i < recM1_HR.size() ? recM1_HR.get(i) : 0.0;
            double m1V2p = i < recM1_V2P_relTTP.size() ? recM1_V2P_relTTP.get(i) : 0.0;
            double m1P2v = i < recM1_P2V_relTTP.size() ? recM1_P2V_relTTP.get(i) : 0.0;
            double m1Sbp = i < recM1_SBP.size() ? recM1_SBP.get(i) : 0.0;
            double m1Dbp = i < recM1_DBP.size() ? recM1_DBP.get(i) : 0.0;
            double m1IbiInput = i < recM1_IbiInput.size() ? recM1_IbiInput.get(i) : 0.0;
            double m1SmoothedIbi = i < recM1_SmoothedIbi.size() ? recM1_SmoothedIbi.get(i) : 0.0;
            int m1UsedSmoothedIbi = i < recM1_UsedSmoothedIbi.size() ? recM1_UsedSmoothedIbi.get(i) : 0;
            double m1AUsed = i < recM1_A_Used.size() ? recM1_A_Used.get(i) : m1A;
            double m1HrUsed = i < recM1_HR_Used.size() ? recM1_HR_Used.get(i) : m1Hr;
            double m1V2pUsed = i < recM1_V2P_relTTP_Used.size() ? recM1_V2P_relTTP_Used.get(i) : m1V2p;
            double m1P2vUsed = i < recM1_P2V_relTTP_Used.size() ? recM1_P2V_relTTP_Used.get(i) : m1P2v;
            double m1SbpRaw = i < recM1_SBP_Raw.size() ? recM1_SBP_Raw.get(i) : 0.0;
            double m1DbpRaw = i < recM1_DBP_Raw.size() ? recM1_DBP_Raw.get(i) : 0.0;
            int m1ClampApplied = i < recM1_ClampApplied.size() ? recM1_ClampApplied.get(i) : 0;
            int m1FeatureClampApplied = i < recM1_FeatureClampApplied.size() ? recM1_FeatureClampApplied.get(i) : 0;
            int m1OutputValid = i < recM1_OutputValid.size() ? recM1_OutputValid.get(i) : 0;
            String m1FeatureClampReason = i < recM1_FeatureClampReason.size() ? recM1_FeatureClampReason.get(i) : "missing";
            String m1RejectReason = i < recM1_RejectReason.size() ? recM1_RejectReason.get(i) : "missing";
            double[] m1Features = new double[] { m1AUsed, m1HrUsed, m1V2pUsed, m1P2vUsed };
            double[] m1MapTerms = CsvFormatUtils.computeLinearTerms(m1MapCoefficients[0], Arrays.copyOfRange(m1MapCoefficients, 1, m1MapCoefficients.length), m1Features);
            double[] m1PpTerms = CsvFormatUtils.computeLinearTerms(m1PpCoefficients[0], Arrays.copyOfRange(m1PpCoefficients, 1, m1PpCoefficients.length), m1Features);
            double[] m1SbpTerms = CsvFormatUtils.computeLinearTerms(m1SbpCoefficients[0], Arrays.copyOfRange(m1SbpCoefficients, 1, m1SbpCoefficients.length), m1Features);
            double[] m1DbpTerms = CsvFormatUtils.computeLinearTerms(m1DbpCoefficients[0], Arrays.copyOfRange(m1DbpCoefficients, 1, m1DbpCoefficients.length), m1Features);
            BPPostProcessor.Result m1PostResult = BPPostprocessReplay.getResult(m1PostResults, i);

            double m2A = i < recM2_A.size() ? recM2_A.get(i) : 0.0;
            double m2Hr = i < recM2_HR.size() ? recM2_HR.get(i) : 0.0;
            double m2V2p = i < recM2_V2P_relTTP.size() ? recM2_V2P_relTTP.get(i) : 0.0;
            double m2P2v = i < recM2_P2V_relTTP.size() ? recM2_P2V_relTTP.get(i) : 0.0;
            double m2E = i < recM2_E.size() ? recM2_E.get(i) : 0.0;
            double m2Stiffness = i < recM2_Stiffness.size() ? recM2_Stiffness.get(i) : 0.0;
            double m2Sbp = i < recM2_SBP.size() ? recM2_SBP.get(i) : 0.0;
            double m2Dbp = i < recM2_DBP.size() ? recM2_DBP.get(i) : 0.0;
            double m2Mean = i < recM2_Mean.size() ? recM2_Mean.get(i) : 0.0;
            double m2Phi = i < recM2_Phi.size() ? recM2_Phi.get(i) : 0.0;
            double m2SinPhi = i < recM2_SinPhi.size() ? recM2_SinPhi.get(i) : 0.0;
            double m2CosPhi = i < recM2_CosPhi.size() ? recM2_CosPhi.get(i) : 1.0;
            double m2FitA = i < recM2_FitA.size() ? recM2_FitA.get(i) : 0.0;
            double m2FitB = i < recM2_FitB.size() ? recM2_FitB.get(i) : 0.0;
            double m2IbiCurrent = i < recM2_IbiCurrent.size() ? recM2_IbiCurrent.get(i) : 0.0;
            double m2SmoothedIbi = i < recM2_SmoothedIbi.size() ? recM2_SmoothedIbi.get(i) : 0.0;
            int m2UsedSmoothedIbi = i < recM2_UsedSmoothedIbi.size() ? recM2_UsedSmoothedIbi.get(i) : 0;
            double m2AUsed = i < recM2_A_Used.size() ? recM2_A_Used.get(i) : m2A;
            double m2HrUsed = i < recM2_HR_Used.size() ? recM2_HR_Used.get(i) : m2Hr;
            double m2V2pUsed = i < recM2_V2P_relTTP_Used.size() ? recM2_V2P_relTTP_Used.get(i) : m2V2p;
            double m2P2vUsed = i < recM2_P2V_relTTP_Used.size() ? recM2_P2V_relTTP_Used.get(i) : m2P2v;
            double m2EUsed = i < recM2_E_Used.size() ? recM2_E_Used.get(i) : m2E;
            double m2StiffnessUsed = i < recM2_Stiffness_Used.size() ? recM2_Stiffness_Used.get(i) : m2Stiffness;
            int m2BeatSampleCount = i < recM2_BeatSampleCount.size() ? recM2_BeatSampleCount.get(i) : 0;
            double m2BeatMin = i < recM2_BeatMin.size() ? recM2_BeatMin.get(i) : 0.0;
            double m2BeatMax = i < recM2_BeatMax.size() ? recM2_BeatMax.get(i) : 0.0;
            double m2BeatRange = i < recM2_BeatRange.size() ? recM2_BeatRange.get(i) : 0.0;
            double m2BeatStd = i < recM2_BeatStd.size() ? recM2_BeatStd.get(i) : 0.0;
            double m2SystoleRatio = i < recM2_SystoleRatio.size() ? recM2_SystoleRatio.get(i) : 0.0;
            double m2DiastoleRatio = i < recM2_DiastoleRatio.size() ? recM2_DiastoleRatio.get(i) : 0.0;
            double m2SbpRaw = i < recM2_SBP_Raw.size() ? recM2_SBP_Raw.get(i) : 0.0;
            double m2DbpRaw = i < recM2_DBP_Raw.size() ? recM2_DBP_Raw.get(i) : 0.0;
            double m2SbpBase = i < recM2_SBP_Base.size() ? recM2_SBP_Base.get(i) : 0.0;
            double m2DbpBase = i < recM2_DBP_Base.size() ? recM2_DBP_Base.get(i) : 0.0;
            double m2SbpCorrection = i < recM2_SBP_Correction.size() ? recM2_SBP_Correction.get(i) : 0.0;
            double m2DbpCorrection = i < recM2_DBP_Correction.size() ? recM2_DBP_Correction.get(i) : 0.0;
            double m2SbpAttemptFinal = i < recM2_SBP_AttemptFinal.size() ? recM2_SBP_AttemptFinal.get(i) : 0.0;
            double m2DbpAttemptFinal = i < recM2_DBP_AttemptFinal.size() ? recM2_DBP_AttemptFinal.get(i) : 0.0;
            int m2ConstraintApplied = i < recM2_ConstraintApplied.size() ? recM2_ConstraintApplied.get(i) : 0;
            int m2ClampApplied = i < recM2_ClampApplied.size() ? recM2_ClampApplied.get(i) : 0;
            int m2FeatureClampApplied = i < recM2_FeatureClampApplied.size() ? recM2_FeatureClampApplied.get(i) : 0;
            int m2OutputValid = i < recM2_OutputValid.size() ? recM2_OutputValid.get(i) : 0;
            String m2FeatureClampReason = i < recM2_FeatureClampReason.size() ? recM2_FeatureClampReason.get(i) : "missing";
            String m2RejectReason = i < recM2_RejectReason.size() ? recM2_RejectReason.get(i) : "missing";
            double[] m2Features = new double[] { m2AUsed, m2HrUsed, m2V2pUsed, m2P2vUsed, m2EUsed };
            double[] m2MapTerms = CsvFormatUtils.computeLinearTerms(m2MapCoefficients[0], Arrays.copyOfRange(m2MapCoefficients, 1, m2MapCoefficients.length), m2Features);
            double[] m2PpTerms = CsvFormatUtils.computeLinearTerms(m2PpCoefficients[0], Arrays.copyOfRange(m2PpCoefficients, 1, m2PpCoefficients.length), m2Features);
            double[] m2SbpTerms = CsvFormatUtils.computeLinearTerms(m2SbpCoefficients[0], Arrays.copyOfRange(m2SbpCoefficients, 1, m2SbpCoefficients.length), m2Features);
            double[] m2DbpTerms = CsvFormatUtils.computeLinearTerms(m2DbpCoefficients[0], Arrays.copyOfRange(m2DbpCoefficients, 1, m2DbpCoefficients.length), m2Features);
            BPPostProcessor.Result m2PostResult = BPPostprocessReplay.getResult(m2PostResults, i);
            SinBPDistortionComparison.VariantResult m2EOnlyVariant =
                    SinBPDistortionComparison.estimateEOnly(m2A, m2Hr, m2V2p, m2P2v, m2E);
            SinBPDistortionComparison.VariantResult m2E2Variant =
                    SinBPDistortionComparison.estimateE2(m2A, m2Hr, m2V2p, m2P2v, m2E);
            SinBPDistortionComparison.VariantResult m2LocalAVariant =
                    SinBPDistortionComparison.estimateLocalA(m2BeatRange, m2Hr, m2V2p, m2P2v, m2E);
            BPPostProcessor.Result m2EOnlyPostResult =
                    CsvFormatUtils.buildVariantPostprocessResult(eOnlyPostProcessor, m2EOnlyVariant);
            BPPostProcessor.Result m2E2PostResult =
                    CsvFormatUtils.buildVariantPostprocessResult(e2PostProcessor, m2E2Variant);
            BPPostProcessor.Result m2LocalAPostResult =
                    CsvFormatUtils.buildVariantPostprocessResult(localAPostProcessor, m2LocalAVariant);

            double m3A = i < recM3_A.size() ? recM3_A.get(i) : 0.0;
            double m3Hr = i < recM3_HR.size() ? recM3_HR.get(i) : 0.0;
            double m3Mean = i < recM3_Mean.size() ? recM3_Mean.get(i) : 0.0;
            double m3Phi = i < recM3_Phi.size() ? recM3_Phi.get(i) : 0.0;
            double m3Sbp = i < recM3_SBP.size() ? recM3_SBP.get(i) : 0.0;
            double m3Dbp = i < recM3_DBP.size() ? recM3_DBP.get(i) : 0.0;
            double m3SinPhi = i < recM3_SinPhi.size() ? recM3_SinPhi.get(i) : 0.0;
            double m3CosPhi = i < recM3_CosPhi.size() ? recM3_CosPhi.get(i) : 1.0;
            double m3FitA = i < recM3_FitA.size() ? recM3_FitA.get(i) : 0.0;
            double m3FitB = i < recM3_FitB.size() ? recM3_FitB.get(i) : 0.0;
            double m3FitRMSE = i < recM3_FitRMSE.size() ? recM3_FitRMSE.get(i) : 0.0;
            double m3IbiCurrent = i < recM3_IbiCurrent.size() ? recM3_IbiCurrent.get(i) : 0.0;
            double m3SmoothedIbi = i < recM3_SmoothedIbi.size() ? recM3_SmoothedIbi.get(i) : 0.0;
            int m3UsedSmoothedIbi = i < recM3_UsedSmoothedIbi.size() ? recM3_UsedSmoothedIbi.get(i) : 0;
            double m3AUsed = i < recM3_A_Used.size() ? recM3_A_Used.get(i) : m3A;
            double m3HrUsed = i < recM3_HR_Used.size() ? recM3_HR_Used.get(i) : m3Hr;
            double m3MeanUsed = i < recM3_Mean_Used.size() ? recM3_Mean_Used.get(i) : m3Mean;
            double m3SinPhiUsed = i < recM3_SinPhi_Used.size() ? recM3_SinPhi_Used.get(i) : m3SinPhi;
            double m3CosPhiUsed = i < recM3_CosPhi_Used.size() ? recM3_CosPhi_Used.get(i) : m3CosPhi;
            int m3BeatSampleCount = i < recM3_BeatSampleCount.size() ? recM3_BeatSampleCount.get(i) : 0;
            double m3BeatMin = i < recM3_BeatMin.size() ? recM3_BeatMin.get(i) : 0.0;
            double m3BeatMax = i < recM3_BeatMax.size() ? recM3_BeatMax.get(i) : 0.0;
            double m3BeatRange = i < recM3_BeatRange.size() ? recM3_BeatRange.get(i) : 0.0;
            double m3BeatStd = i < recM3_BeatStd.size() ? recM3_BeatStd.get(i) : 0.0;
            double m3SystoleRatio = i < recM3_SystoleRatio.size() ? recM3_SystoleRatio.get(i) : 0.0;
            double m3DiastoleRatio = i < recM3_DiastoleRatio.size() ? recM3_DiastoleRatio.get(i) : 0.0;
            double m3SbpRaw = i < recM3_SBP_Raw.size() ? recM3_SBP_Raw.get(i) : 0.0;
            double m3DbpRaw = i < recM3_DBP_Raw.size() ? recM3_DBP_Raw.get(i) : 0.0;
            double m3SbpAttemptFinal = i < recM3_SBP_AttemptFinal.size() ? recM3_SBP_AttemptFinal.get(i) : 0.0;
            double m3DbpAttemptFinal = i < recM3_DBP_AttemptFinal.size() ? recM3_DBP_AttemptFinal.get(i) : 0.0;
            int m3ConstraintApplied = i < recM3_ConstraintApplied.size() ? recM3_ConstraintApplied.get(i) : 0;
            int m3ClampApplied = i < recM3_ClampApplied.size() ? recM3_ClampApplied.get(i) : 0;
            int m3FeatureClampApplied = i < recM3_FeatureClampApplied.size() ? recM3_FeatureClampApplied.get(i) : 0;
            int m3OutputValid = i < recM3_OutputValid.size() ? recM3_OutputValid.get(i) : 0;
            String m3FeatureClampReason = i < recM3_FeatureClampReason.size() ? recM3_FeatureClampReason.get(i) : "missing";
            String m3RejectReason = i < recM3_RejectReason.size() ? recM3_RejectReason.get(i) : "missing";
            double[] m3Features = new double[] { m3AUsed, m3HrUsed, m3MeanUsed, m3SinPhiUsed, m3CosPhiUsed };
            double[] m3MapTerms = CsvFormatUtils.computeLinearTerms(m3MapCoefficients[0], Arrays.copyOfRange(m3MapCoefficients, 1, m3MapCoefficients.length), m3Features);
            double[] m3PpTerms = CsvFormatUtils.computeLinearTerms(m3PpCoefficients[0], Arrays.copyOfRange(m3PpCoefficients, 1, m3PpCoefficients.length), m3Features);
            double[] m3SbpTerms = CsvFormatUtils.computeLinearTerms(m3SbpCoefficients[0], Arrays.copyOfRange(m3SbpCoefficients, 1, m3SbpCoefficients.length), m3Features);
            double[] m3DbpTerms = CsvFormatUtils.computeLinearTerms(m3DbpCoefficients[0], Arrays.copyOfRange(m3DbpCoefficients, 1, m3DbpCoefficients.length), m3Features);
            BPPostProcessor.Result m3PostResult = BPPostprocessReplay.getResult(m3PostResults, i);

            csvContent.append(sessionId).append(", ")
                    .append(subjectId).append(", ")
                    .append(sessionNumber).append(", ")
                    .append(i < recModeIndex.size() ? recModeIndex.get(i) : activeMode).append(", ")
                    .append(i < recBeatIndex.size() ? recBeatIndex.get(i) : (i + 1)).append(", ")
                    .append(timestampMs).append(", ")
                    .append(timestampMs).append(", ")
                    .append(wallTimeIso).append(", ")
                    .append(String.format(Locale.getDefault(), "%.3f", elapsedSeconds)).append(", ")
                    .append(appVersion).append(", ")
                    .append(coefficientVersion).append(", ")
                    .append(i < recIso.size() ? recIso.get(i) : state.iso).append(", ")
                    .append(i < recExposureTime.size() ? recExposureTime.get(i) : state.exposureTime).append(", ")
                    .append(i < recWhiteBalanceMode.size() ? recWhiteBalanceMode.get(i) : state.whiteBalanceMode).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recFocusDistance.size() ? recFocusDistance.get(i) : state.focusDistance)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recFNumber.size() ? recFNumber.get(i) : state.fNumber)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recAperture.size() ? recAperture.get(i) : state.aperture)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recSensorSensitivity.size() ? recSensorSensitivity.get(i) : state.sensorSensitivity)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recColorTemperature.size() ? recColorTemperature.get(i) : state.colorTemperature)).append(", ")
                    .append(i < recFps.size() ? recFps.get(i) : GreenValueAnalyzer.DEFAULT_FPS).append(", ")
                    .append(i < recIsValidBeat.size() ? recIsValidBeat.get(i) : 1).append(", ")
                    .append(i < recArtifactFlag.size() ? recArtifactFlag.get(i) : 0).append(", ")
                    .append("").append(", ")  // ref_SBP (連続血圧計の参照値、後で追加)
                    .append("").append(", ")  // ref_DBP (連続血圧計の参照値、後で追加)
                    // Method1 (RealTimeBP)
                    .append(String.format(Locale.getDefault(), "%.4f", m1A)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1Hr)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1V2p)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1P2v)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1Sbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1Dbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1Sbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1Dbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1IbiInput)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1SmoothedIbi)).append(", ")
                    .append(m1UsedSmoothedIbi).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1AUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1HrUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1V2pUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1P2vUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1SbpRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1DbpRaw)).append(", ")
                    .append(m1ClampApplied).append(", ")
                    .append(m1FeatureClampApplied).append(", ")
                    .append(m1OutputValid).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(m1FeatureClampReason)).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(m1RejectReason)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1PostResult.mapRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1PostResult.ppRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1PostResult.mapSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1PostResult.ppSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1PostResult.mapCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m1PostResult.ppCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1PostResult.sbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1PostResult.dbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1PostResult.sbpCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m1PostResult.dbpCalibrated)).append(", ")
                    .append(m1PostResult.postprocessApplied).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m1PostCoefficients[0])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m1PostCoefficients[1])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m1PostCoefficients[2])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m1PostCoefficients[3])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaMap())).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaPp())).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m1SbpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m1DbpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatValues(m1SbpTerms)).append(", ")
                    .append(CsvFormatUtils.formatValues(m1DbpTerms)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m1MapCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m1PpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatValues(m1MapTerms)).append(", ")
                    .append(CsvFormatUtils.formatValues(m1PpTerms)).append(", ")
                    // Method2
                    .append(String.format(Locale.getDefault(), "%.4f", m2A)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2Hr)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2V2p)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2P2v)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2E)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2Stiffness)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2Sbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2Dbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2Sbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2Dbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2Mean)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2Phi)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2SinPhi)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2CosPhi)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2FitA)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2FitB)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2IbiCurrent)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2SmoothedIbi)).append(", ")
                    .append(m2UsedSmoothedIbi).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2AUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2HrUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2V2pUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2P2vUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2EUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2StiffnessUsed)).append(", ")
                    .append(m2BeatSampleCount).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2BeatMin)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2BeatMax)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2BeatRange)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2BeatStd)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2SystoleRatio)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2DiastoleRatio)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2SbpRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2DbpRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2SbpBase)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2DbpBase)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2SbpCorrection)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2DbpCorrection)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2SbpAttemptFinal)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2DbpAttemptFinal)).append(", ")
                    .append(m2ConstraintApplied).append(", ")
                    .append(m2ClampApplied).append(", ")
                    .append(m2FeatureClampApplied).append(", ")
                    .append(m2OutputValid).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(m2FeatureClampReason)).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(m2RejectReason)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2PostResult.mapRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2PostResult.ppRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2PostResult.mapSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2PostResult.ppSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2PostResult.mapCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m2PostResult.ppCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2PostResult.sbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2PostResult.dbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2PostResult.sbpCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m2PostResult.dbpCalibrated)).append(", ")
                    .append(m2PostResult.postprocessApplied).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m2PostCoefficients[0])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m2PostCoefficients[1])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m2PostCoefficients[2])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m2PostCoefficients[3])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaMap())).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaPp())).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2SbpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2DbpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2SbpBaseCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2DbpBaseCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2SbpCorrectionCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2DbpCorrectionCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatValues(m2SbpTerms)).append(", ")
                    .append(CsvFormatUtils.formatValues(m2DbpTerms)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2MapCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m2PpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatValues(m2MapTerms)).append(", ")
                    .append(CsvFormatUtils.formatValues(m2PpTerms)).append(", ");
            CsvFormatUtils.appendVariantValues(csvContent, m2EOnlyVariant, m2EOnlyPostResult, m2PostCoefficients);
            csvContent.append(", ");
            CsvFormatUtils.appendVariantValues(csvContent, m2E2Variant, m2E2PostResult, m2PostCoefficients);
            csvContent.append(", ");
            CsvFormatUtils.appendVariantValues(csvContent, m2LocalAVariant, m2LocalAPostResult, m2PostCoefficients);
            csvContent.append(", ")
                    // Method3 (SinBP_M)
                    .append(String.format(Locale.getDefault(), "%.4f", m3A)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3Hr)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3Mean)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3Phi)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3Sbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3Dbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3Sbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3Dbp)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3SinPhi)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3CosPhi)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3FitA)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3FitB)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3FitRMSE)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3IbiCurrent)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3SmoothedIbi)).append(", ")
                    .append(m3UsedSmoothedIbi).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3AUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3HrUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3MeanUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3SinPhiUsed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3CosPhiUsed)).append(", ")
                    .append(m3BeatSampleCount).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3BeatMin)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3BeatMax)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3BeatRange)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3BeatStd)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3SystoleRatio)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3DiastoleRatio)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3SbpRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3DbpRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3SbpAttemptFinal)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3DbpAttemptFinal)).append(", ")
                    .append(m3ConstraintApplied).append(", ")
                    .append(m3ClampApplied).append(", ")
                    .append(m3FeatureClampApplied).append(", ")
                    .append(m3OutputValid).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(m3FeatureClampReason)).append(", ")
                    .append(CsvFormatUtils.sanitizeCsvText(m3RejectReason)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3PostResult.mapRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3PostResult.ppRaw)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3PostResult.mapSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3PostResult.ppSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3PostResult.mapCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", m3PostResult.ppCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3PostResult.sbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3PostResult.dbpSmoothed)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3PostResult.sbpCalibrated)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", m3PostResult.dbpCalibrated)).append(", ")
                    .append(m3PostResult.postprocessApplied).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m3PostCoefficients[0])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m3PostCoefficients[1])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m3PostCoefficients[2])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", m3PostCoefficients[3])).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaMap())).append(", ")
                    .append(String.format(Locale.getDefault(), "%.6f", BPPostProcessor.getAlphaPp())).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m3SbpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m3DbpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatValues(m3SbpTerms)).append(", ")
                    .append(CsvFormatUtils.formatValues(m3DbpTerms)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m3MapCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatCoefficients(m3PpCoefficients)).append(", ")
                    .append(CsvFormatUtils.formatValues(m3MapTerms)).append(", ")
                    .append(CsvFormatUtils.formatValues(m3PpTerms)).append(", ");
            RealtimeBaselineReplay.appendValues(csvContent, baselineResults, i);
            csvContent
                    .append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recBeatMedianContactArea.size() ? recBeatMedianContactArea.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", i < recBeatMedianTouchPressure.size() ? recBeatMedianTouchPressure.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recBeatMedianYMean.size() ? recBeatMedianYMean.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recBeatMedianUMean.size() ? recBeatMedianUMean.get(i) : 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.2f", i < recBeatMedianVMean.size() ? recBeatMedianVMean.get(i) : 0.0)).append(", ")
                    .append(i < recBeatPhase.size() ? recBeatPhase.get(i) : state.phase).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", computeImuAccelRmsOnMedianForBeat(i, state.samples))).append(", ")
                    // WHY: PSDピーク推定は端末ループへ載せず、IMU_DataからPC側で再計算する。
                    .append(String.format(Locale.getDefault(), "%.4f", 0.0)).append(", ")
                    .append(String.format(Locale.getDefault(), "%.4f", computeVibDutyForBeat(i)))
                    .append("\n");
        }

        try {
            RecordingPersistence.write(csvFile, csvContent.toString());
        } catch (IOException e) {
            if (showToast) toast.accept("学習用データ 保存失敗");
            throw e;
        }
        if (showToast) toast.accept("学習用データ 保存完了");

        // PCにも保存（mode-1の場合）
        saveToPCIfConnected(name, name + "_Training_Data.csv", csvContent.toString(), isMode1);
    }

}

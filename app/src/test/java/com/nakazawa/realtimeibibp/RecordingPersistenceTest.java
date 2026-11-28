package com.nakazawa.realtimeibibp;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class RecordingPersistenceTest {
    private static final String SESSION_ID = "subject01_20261126_1";
    private static final long START_MS = 1_795_000_000_000L;
    private static final long FRAME_NS = 81_030_000_000L;
    private static final String METADATA = "{\"session_id\":\"" + SESSION_ID
            + "\",\"subject_id\":\"subject01\",\"session_number\":1,\"mode\":11"
            + ",\"completed\":true,\"task_type\":\"handgrip\",\"task_source\":\"pc\"}";

    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void completeRunsOnlyAfterWaveImuTrainingAndMetadataExist() throws Exception {
        File downloads = temp.newFolder();
        RecordingData session = capturedFrame(downloads, SESSION_ID, FRAME_NS);
        AtomicInteger completions = new AtomicInteger();
        session.saveSession(SESSION_ID, false, exportState(FRAME_NS), () -> METADATA, () -> {
            for (String suffix : new String[] {"_Wave_Data.csv", "_IMU_Data.csv", "_Training_Data.csv", "_meta.json"}) {
                assertTrue(file(downloads, SESSION_ID, suffix).length() > 0L);
            }
            completions.incrementAndGet();
        });

        assertEquals(1, completions.get());
        assertEquals(METADATA, new String(Files.readAllBytes(file(downloads, SESSION_ID, "_meta.json").toPath()), java.nio.charset.StandardCharsets.UTF_8));
        List<String> wave = Files.readAllLines(file(downloads, SESSION_ID, "_Wave_Data.csv").toPath());
        assertEquals(2, wave.size());
        assertEquals(23, wave.get(0).split(", ").length);
        assertEquals(23, wave.get(1).split(", ").length);
        assertEquals(Long.toString(FRAME_NS), wave.get(1).split(", ")[18]);
        List<String> imu = Files.readAllLines(file(downloads, SESSION_ID, "_IMU_Data.csv").toPath());
        assertEquals(2, imu.size());
        assertEquals("t_elapsed_ns, accel_x, accel_y, accel_z, gyro_x, gyro_y, gyro_z, vib_state, burst_id, phase",
                imu.get(0));
        assertTrue(imu.get(1).startsWith(FRAME_NS + ", "));
        assertTrue(Files.readAllLines(file(downloads, SESSION_ID, "_Training_Data.csv").toPath())
                .get(0).startsWith("session_id, subject_id, session_number, mode, beat_index,"));
    }

    @Test
    public void requiredFileFailuresAndMetadataFailuresPreventCompletion() throws Exception {
        for (String suffix : new String[] {"_Wave_Data.csv", "_IMU_Data.csv", "_Training_Data.csv", "_meta.json"}) {
            File downloads = temp.newFolder();
            assertTrue(file(downloads, SESSION_ID, suffix).mkdir());
            RecordingData session = capturedFrame(downloads, SESSION_ID, FRAME_NS);
            assertThrows(IOException.class, () -> session.saveSession(SESSION_ID, false,
                    exportState(FRAME_NS), () -> METADATA, () -> fail("Unexpected persist complete for " + suffix)));
            assertFalse(file(downloads, SESSION_ID, "_meta.json").isFile());
            if (!"_Training_Data.csv".equals(suffix)) {
                assertTrue(file(downloads, SESSION_ID, "_Training_Data.csv").isFile());
            }
        }
    }

    @Test
    public void metadataSerializationFailureLeavesDataWithoutACompletionMarker() throws Exception {
        File downloads = temp.newFolder();
        RecordingData session = capturedFrame(downloads, SESSION_ID, FRAME_NS);
        assertThrows(IOException.class, () -> session.saveSession(SESSION_ID, false, exportState(FRAME_NS),
                () -> { throw new IOException("Could not encode metadata"); },
                () -> fail("Unexpected persist complete")));
        assertTrue(file(downloads, SESSION_ID, "_Training_Data.csv").isFile());
        assertFalse(file(downloads, SESSION_ID, "_meta.json").exists());
    }

    @Test
    public void exportsKeepTheStoppedSessionAndItsOwnFrameAndImuClocks() throws Exception {
        File downloads = temp.newFolder();
        RecordingData stopped = capturedFrame(downloads, SESSION_ID, FRAME_NS);
        RecordingData replacement = capturedFrame(downloads, "subject02_20261126_1", FRAME_NS + 1_000_000L);
        // The old export runs after the replacement has already appended a frame.
        stopped.saveSession(SESSION_ID, false, exportState(FRAME_NS), () -> METADATA, () -> {});
        replacement.saveWaveDataToCsv("subject02_20261126_1", false);

        List<String> wave = Files.readAllLines(file(downloads, SESSION_ID, "_Wave_Data.csv").toPath());
        assertEquals(Long.toString(FRAME_NS), wave.get(1).split(", ")[18]);
        List<String> nextWave = Files.readAllLines(file(downloads, "subject02_20261126_1", "_Wave_Data.csv").toPath());
        assertEquals(Long.toString(FRAME_NS + 1_000_000L), nextWave.get(1).split(", ")[18]);
        assertEquals(METADATA, new String(Files.readAllBytes(file(downloads, SESSION_ID, "_meta.json").toPath()), java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(Files.readAllLines(file(downloads, SESSION_ID, "_IMU_Data.csv").toPath())
                .get(1).startsWith(FRAME_NS + ", "));
    }

    private static RecordingData capturedFrame(File downloads, String sessionId, long sensorTimestampNs) {
        // Same columns populated by GreenValueAnalyzer.recordWaveFrame() and its sin placeholder.
        RecordingData data = new RecordingData(null, downloads, message -> {}, sessionId,
                "subject01", 1, 11, "1.0", "2026-04-10-smartphone-baseline-4session", START_MS);
        data.recValue.add(6.7);
        data.recGreenRaw.add(100.2);
        data.recValTs.add(START_MS + 30);
        data.recYMean.add(102.0);
        data.recUMean.add(128.0);
        data.recVMean.add(129.0);
        data.recRMean.add(101.7);
        data.recGMean.add(100.2);
        data.recBMean.add(100.1);
        data.recContactArea.add(17_000.0);
        data.recTouchPressure.add(0.3);
        data.recTouchCx.add(120.0);
        data.recTouchCy.add(42.0);
        data.recTouchMajor.add(45.0);
        data.recTouchMinor.add(37.0);
        data.recTouchValid.add(1);
        data.recPhase.add(0);
        data.recPressTarget.add(0.0);
        data.recElapsedNs.add(sensorTimestampNs);
        data.recCallbackElapsedNs.add(sensorTimestampNs + 200_000L);
        data.recVibState.add(VibrationBurstController.STATE_OFF);
        data.recBurstId.add(0);
        data.recSinWave.add(0.0);
        data.recSinAmplitude.add(0.0);
        data.recSinMean.add(0.0);
        data.recSinIBI.add(0.0);
        data.recSinTs.add(START_MS + 30);
        return data;
    }

    private static RecordingData.ExportState exportState(long sensorTimestampNs) {
        ImuRecorder.Sample sample = new ImuRecorder.Sample(sensorTimestampNs,
                0.12f, -0.03f, 9.81f, 0.0f, 0.01f, 0.0f, VibrationBurstController.STATE_OFF, 0, 0);
        return new RecordingData.ExportState(0, List.of(sample),
                600, 10_000_000L, 1, 0.0, 2.2, 2.2, 600.0, 0.0);
    }

    private static File file(File downloads, String baseName, String suffix) {
        return new File(downloads, baseName + suffix);
    }

    @Test
    public void writeReplacesAtomicallyAndLeavesNoTemporaryFile() throws Exception {
        File downloads = temp.newFolder();
        File target = new File(downloads, SESSION_ID + "_Training_Data.csv");
        RecordingPersistence.write(target, "autosave\n");
        RecordingPersistence.write(target, "final\n");
        assertEquals("final\n", new String(Files.readAllBytes(target.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        assertArrayEquals(new String[] {target.getName()}, downloads.list());
    }

    @Test
    public void failedWriteKeepsTheEarlierFileAndRemovesTheTemporaryFile() throws Exception {
        File downloads = temp.newFolder();
        File blocked = new File(downloads, SESSION_ID + "_Wave_Data.csv");
        assertTrue(blocked.mkdir());
        assertTrue(new File(blocked, "keep").createNewFile());
        assertThrows(IOException.class, () -> RecordingPersistence.write(blocked, "data\n"));
        assertTrue(new File(blocked, "keep").exists());
        assertArrayEquals(new String[] {blocked.getName()}, downloads.list());
    }

    @Test
    public void temporaryNameDoesNotGrowWithTheFinalName() throws Exception {
        File downloads = temp.newFolder();
        char[] name = new char[236];  // final name 254 bytes: fits, but "." + name + ".tmp" would not
        java.util.Arrays.fill(name, 'a');
        File target = new File(downloads, new String(name) + "_Training_Data.csv");
        RecordingPersistence.write(target, "row\n");
        assertArrayEquals(new String[] {target.getName()}, downloads.list());
    }
}

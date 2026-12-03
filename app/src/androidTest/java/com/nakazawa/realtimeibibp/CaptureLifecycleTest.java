package com.nakazawa.realtimeibibp;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.widget.Spinner;

import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CaptureLifecycleTest {
    @Before
    public void grantCameraPermission() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .grantRuntimePermission(context.getPackageName(), Manifest.permission.CAMERA);
    }

    @Test
    public void manualBackAndRecreationPreserveTheRecordingAndItsPinnedLogic() {
        AtomicReference<CaptureViewModel> owner = new AtomicReference<>();
        AtomicReference<String> recordingId = new AtomicReference<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                CaptureViewModel capture = captureOf(activity);
                owner.set(capture);
                Spinner logic = activity.findViewById(R.id.spinnerLogicSelection);
                logic.setSelection(1);
                activity.findViewById(R.id.start_button).performClick();
                assertTrue(capture.recording);
                assertFalse(logic.isEnabled());
                assertEquals("Logic2", capture.analyzer.getActiveLogic());
                capture.analyzer.setActiveLogic("Logic1");
                assertEquals("Logic2", capture.analyzer.getActiveLogic());
                recordingId.set(capture.analyzer.recordingId());
                activity.getOnBackPressedDispatcher().onBackPressed();
                assertFalse(activity.isFinishing());
                assertTrue(capture.recording);
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                CaptureViewModel capture = captureOf(activity);
                assertSame(owner.get(), capture);
                assertEquals(recordingId.get(), capture.analyzer.recordingId());
                assertTrue(capture.manualMillisRemaining > 0L);
                Spinner logic = activity.findViewById(R.id.spinnerLogicSelection);
                assertFalse(logic.isEnabled());
                assertEquals(1, logic.getSelectedItemPosition());
            });
        }
    }

    @Test
    public void recreationDoesNotReplayEitherInitialOrNewStartIntents() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String session = "lifecycle_" + UUID.randomUUID();
        Intent launch = new Intent(context, MainActivity.class)
                .setAction(MainActivity.ACTION_START_AUTOMATED_SESSION)
                .putExtra(MainActivity.EXTRA_SESSION_ID, session)
                .putExtra(MainActivity.EXTRA_SUBJECT_ID, "subject01")
                .putExtra(MainActivity.EXTRA_SESSION_NUMBER, 1)
                .putExtra(MainActivity.EXTRA_MODE, 11)
                .putExtra(TaskSelection.TASK_TYPE, "handgrip")
                .putExtra(AutomationSession.LAUNCH_ID, UUID.randomUUID().toString());
        AtomicReference<CaptureViewModel> owner = new AtomicReference<>();
        AtomicReference<String> recordingId = new AtomicReference<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(launch)) {
            scenario.onActivity(activity -> {
                CaptureViewModel capture = captureOf(activity);
                owner.set(capture);
                recordingId.set(capture.analyzer.recordingId());
                assertNotNull(recordingId.get());
                assertNull(activity.getIntent().getAction());
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                CaptureViewModel capture = captureOf(activity);
                assertSame(owner.get(), capture);
                assertEquals(recordingId.get(), capture.analyzer.recordingId());
                assertNull(activity.getIntent().getAction());
                activity.onNewIntent(new Intent(launch)
                        .putExtra(AutomationSession.LAUNCH_ID, UUID.randomUUID().toString()));
                assertNotEquals(recordingId.get(), capture.analyzer.recordingId());
                recordingId.set(capture.analyzer.recordingId());
                assertTrue(capture.isSaving());
                assertNull(activity.getIntent().getAction());
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                CaptureViewModel capture = captureOf(activity);
                assertSame(owner.get(), capture);
                assertTrue(capture.recording);
                assertEquals(recordingId.get(), capture.analyzer.recordingId());
                assertNull(activity.getIntent().getAction());
            });
        }
    }

    @Test
    public void legacyStartsReplaceCaptureAndRunDuringAnOutstandingSave() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String session = "legacy_" + UUID.randomUUID();
        Intent launch = new Intent(context, MainActivity.class)
                .setAction(MainActivity.ACTION_START_AUTOMATED_SESSION)
                .putExtra(MainActivity.EXTRA_SESSION_ID, session)
                .putExtra(MainActivity.EXTRA_SUBJECT_ID, "subject01")
                .putExtra(MainActivity.EXTRA_SESSION_NUMBER, 1)
                .putExtra(MainActivity.EXTRA_MODE, 11);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(launch)) {
            scenario.onActivity(activity -> {
                CaptureViewModel capture = captureOf(activity);
                String firstId = capture.analyzer.recordingId();
                assertNotNull(firstId);
                activity.onNewIntent(new Intent(launch));
                String secondId = capture.analyzer.recordingId();
                assertNotNull(secondId);
                assertNotEquals(firstId, secondId);
                assertTrue(capture.isSaving());

                Intent matchedStop = new Intent(context, MainActivity.class)
                        .setAction(MainActivity.ACTION_STOP_AUTOMATED_SESSION)
                        .putExtra(TaskSelection.MATCH_SESSION, true)
                        .putExtra(MainActivity.EXTRA_SESSION_ID, session)
                        .putExtra(AutomationSession.RECORDING_ID, firstId);
                activity.onNewIntent(matchedStop);
                assertEquals(secondId, capture.analyzer.recordingId());
                activity.onNewIntent(matchedStop.putExtra(AutomationSession.RECORDING_ID, secondId));
                assertFalse(capture.recording);
                assertTrue(activity.findViewById(R.id.spinnerLogicSelection).isEnabled());
                assertTrue(capture.isSaving());

                activity.onNewIntent(new Intent(launch));
                assertTrue(capture.recording);
                assertTrue(capture.isSaving());
                assertNotEquals(secondId, capture.analyzer.recordingId());
            });
        }
    }

    private static CaptureViewModel captureOf(MainActivity activity) {
        return new ViewModelProvider(activity).get(CaptureViewModel.class);
    }
}

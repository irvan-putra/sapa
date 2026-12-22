package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/** The moderator screen without a camera and without a model: what it shows and what the buttons do. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainActivityTest {

    /** The screen with the pose counter replaced, because the counter needs the native runtime. */
    public static class NoCamera extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) { return null; }
    }

    private static void denyCamera() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
    }

    private static void collect(View v, List<View> out) {
        out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    private static String allText(View root) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        StringBuilder sb = new StringBuilder();
        for (View v : all) if (v instanceof TextView) sb.append(((TextView) v).getText()).append('\n');
        return sb.toString();
    }

    private static Button button(View root, String text) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        for (View v : all) if (v instanceof Button && text.equals(((Button) v).getText().toString())) return (Button) v;
        return null;
    }

    private static List<Button> buttons(View root, String text) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        List<Button> out = new ArrayList<>();
        for (View v : all) if (v instanceof Button && text.equals(((Button) v).getText().toString())) out.add((Button) v);
        return out;
    }

    private static CheckBox checkBox(View root, String prefix) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        for (View v : all) if (v instanceof CheckBox && ((CheckBox) v).getText().toString().startsWith(prefix)) return (CheckBox) v;
        return null;
    }

    private NoCamera launch() {
        denyCamera();
        return Robolectric.buildActivity(NoCamera.class).setup().get();
    }

    @Test public void theScreenExplainsItselfAndStartsWithNothingCounted() {
        NoCamera a = launch();
        String text = allText(a.getWindow().getDecorView());
        assertTrue(text.contains("Audience Moderator"));
        assertTrue("it says frames stay on the phone", text.contains("Camera frames stay on this phone"));
        assertTrue(text.contains("Camera is off."));
        assertTrue(text.contains("(no rounds yet)"));
        assertTrue(text.contains("Jev: no photo sent yet"));
        assertTrue("the model line names what is inside", text.contains("YOLOv8n-pose by Ultralytics"));
    }

    @Test public void theManualButtonsCorrectTheCountByEye() {
        NoCamera a = launch();
        List<Button> plus = buttons(a.getWindow().getDecorView(), "+");
        assertFalse("there is a plus for people and one for hands", plus.isEmpty());
        // The first click is absorbed: it sets the count, then ticking "Use manual numbers" copies the
        // camera count (still 0) over it. This pins what ships; the quirk is reported, not fixed here.
        plus.get(0).performClick();
        plus.get(0).performClick();
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the source says manual: " + text, text.contains("source: manual numbers"));
        assertTrue("the first click is lost and the second one counts",
                text.contains("source: manual numbers (people 1, hands 0)"));
    }

    @Test public void theFirstCorrectionIsLostBecauseTheCheckboxListenerCopiesTheCameraCount() {
        NoCamera a = launch();
        View root = a.getWindow().getDecorView();
        Button plus = buttons(root, "+").get(0);
        plus.performClick();   // manualP becomes 1, then setChecked(true) fires the listener: manualP = people (0)
        assertTrue("after one tap the manual count is still the camera count: " + allText(root),
                allText(root).contains("source: manual numbers (people 0, hands 0)"));
        plus.performClick();   // the checkbox is already ticked, so the listener does not fire
        assertTrue("after two taps it is one: " + allText(root),
                allText(root).contains("source: manual numbers (people 1, hands 0)"));
    }

    @Test public void theCountNeverGoesBelowZero() {
        NoCamera a = launch();
        List<Button> minus = buttons(a.getWindow().getDecorView(), "-");
        minus.get(0).performClick();
        assertTrue(allText(a.getWindow().getDecorView()).contains("0 / -"));
    }

    @Test public void aRandomPickNeedsACountFirstThenNamesOne() {
        NoCamera a = launch();
        Button pick = button(a.getWindow().getDecorView(), "Random number 1..N (no camera)");
        assertNotNull(pick);
        pick.performClick();
        assertTrue(allText(a.getWindow().getDecorView()).contains("Set a people count first"));
        // two clicks, because the first one is absorbed by the manual checkbox listener
        buttons(a.getWindow().getDecorView(), "+").get(0).performClick();
        buttons(a.getWindow().getDecorView(), "+").get(0).performClick();
        pick.performClick();
        assertTrue(allText(a.getWindow().getDecorView()).contains("of 1"));
    }

    @Test public void startingTheCameraWithoutPermissionAsksForIt() {
        NoCamera a = launch();
        Button cam = button(a.getWindow().getDecorView(), "Start camera");
        assertNotNull(cam);
        cam.performClick();
        assertNotNull("the app asks for the camera", Shadows.shadowOf(a).getLastRequestedPermission());
    }

    @Test public void theWideScanBoxIsOffByDefaultAndSaysWhatItCosts() {
        NoCamera a = launch();
        CheckBox wide = checkBox(a.getWindow().getDecorView(), "Wide-room scan");
        assertNotNull(wide);
        assertFalse(wide.isChecked());
        assertTrue(wide.getText().toString().contains("7 passes"));
    }

    @Test public void aCrashNoteIsShortAndHasNoExceptionMessage() {
        Throwable t = new IllegalStateException("secret typed text", new RuntimeException("also secret"));
        String trace = MainActivity.safeTrace(t);
        assertTrue(trace.contains("java.lang.IllegalStateException"));
        assertTrue(trace.contains("caused by"));
        assertFalse("the message must not be written down", trace.contains("secret"));
    }
}

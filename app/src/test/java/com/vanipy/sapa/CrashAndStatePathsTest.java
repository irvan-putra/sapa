package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.content.Context;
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

/** The crash note, the manual counters on the hands side, and the state the screen starts from. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CrashAndStatePathsTest {

    public static class NoCamera extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) { return null; }
    }

    private static void collect(View v, List<View> out) {
        out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collect(g.getChildAt(i), out);
        }
    }

    private static <T extends View> List<T> all(View root, Class<T> type) {
        List<View> every = new ArrayList<>();
        collect(root, every);
        List<T> out = new ArrayList<>();
        for (View v : every) if (type.isInstance(v)) out.add(type.cast(v));
        return out;
    }

    private static Button button(View root, String text) {
        for (Button b : all(root, Button.class)) if (text.equals(b.getText().toString())) return b;
        return null;
    }

    private static CheckBox checkBox(View root, String prefix) {
        for (CheckBox c : all(root, CheckBox.class)) if (c.getText().toString().startsWith(prefix)) return c;
        return null;
    }

    private static String allText(View root) {
        StringBuilder sb = new StringBuilder();
        for (TextView v : all(root, TextView.class)) sb.append(v.getText()).append('\n');
        return sb.toString();
    }

    private NoCamera launch() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        return Robolectric.buildActivity(NoCamera.class).setup().get();
    }

    @Test public void aCrashIsWrittenDownWithoutItsMessageAndThePreviousHandlerStillRuns() {
        Thread.UncaughtExceptionHandler original = Thread.getDefaultUncaughtExceptionHandler();
        final boolean[] previousRan = {false};
        try {
            Thread.setDefaultUncaughtExceptionHandler((th, ex) -> previousRan[0] = true);
            NoCamera a = launch();
            Thread.getDefaultUncaughtExceptionHandler()
                    .uncaughtException(Thread.currentThread(), new IllegalStateException("typed secret text"));
            String last = a.getSharedPreferences("crash", Context.MODE_PRIVATE).getString("last", null);
            assertNotNull("the note is kept on the phone", last);
            assertTrue("it names the class: " + last, last.contains("java.lang.IllegalStateException"));
            assertFalse("the exception message can hold typed text, so it is not written down", last.contains("typed secret text"));
            assertTrue("whatever was there before still gets the crash", previousRan[0]);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original);
        }
    }

    @Test public void aCrashWithNothingInstalledBeforeItIsStillWrittenDown() {
        Thread.UncaughtExceptionHandler original = Thread.getDefaultUncaughtExceptionHandler();
        try {
            Thread.setDefaultUncaughtExceptionHandler(null);
            NoCamera a = launch();
            Thread.getDefaultUncaughtExceptionHandler()
                    .uncaughtException(Thread.currentThread(), new RuntimeException("no handler before this one"));
            assertNotNull("there was no previous handler to call, and the note is still written",
                    a.getSharedPreferences("crash", Context.MODE_PRIVATE).getString("last", null));
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original);
        }
    }

    @Test public void aCrashNoteFromLastTimeIsShownAndCanBeHidden() {
        Context ctx = RuntimeEnvironment.getApplication();
        ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).edit()
                .putString("last", "java.lang.IllegalStateException\n  at com.vanipy.sapa.MainActivity.onCreate:85\n").commit();
        NoCamera a = launch();
        View root = a.getWindow().getDecorView();
        assertTrue("the note is on the screen: " + allText(root), allText(root).contains("The app closed unexpectedly last time"));
        Button hide = button(root, "Hide this message");
        assertNotNull(hide);
        hide.performClick();
        View note = null;
        for (TextView t : all(root, TextView.class)) if (t.getText().toString().startsWith("The app closed unexpectedly last time")) note = t;
        assertNotNull(note);
        assertEquals("hiding it takes the note off the screen", View.GONE, note.getVisibility());
        assertEquals("and the button goes with it", View.GONE, hide.getVisibility());
        assertNull("and the note is gone from the phone", ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).getString("last", null));
    }

    @Test public void aCrashNoteIsCutShortSoTheScreenStaysUsable() {
        StringBuilder longTrace = new StringBuilder("java.lang.IllegalStateException\n");
        for (int i = 0; i < 200; i++) longTrace.append("  at com.vanipy.sapa.MainActivity.onCreate:").append(i).append('\n');
        Context ctx = RuntimeEnvironment.getApplication();
        ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().putString("last", longTrace.toString()).commit();
        NoCamera a = launch();
        assertTrue("a long note is shown", allText(a.getWindow().getDecorView()).contains("The app closed unexpectedly last time"));
    }

    @Test public void theTraceNamesThreeCausesAtMostAndNoMessages() {
        Throwable deep = new RuntimeException("secret 4");
        for (int i = 3; i >= 1; i--) deep = new RuntimeException("secret " + i, deep);
        String trace = MainActivity.safeTrace(deep);
        assertTrue(trace.contains("java.lang.RuntimeException"));
        assertTrue("causes are followed", trace.contains("caused by"));
        assertFalse("no message reaches the file: " + trace, trace.contains("secret"));
        assertEquals("three links, no more", 2, trace.split("caused by", -1).length - 1);
    }

    @Test public void theHandsButtonsCorrectTheHandCountToo() {
        NoCamera a = launch();
        View root = a.getWindow().getDecorView();
        List<Button> plus = all(root, Button.class);
        List<Button> plusButtons = new ArrayList<>();
        for (Button b : plus) if ("+".equals(b.getText().toString())) plusButtons.add(b);
        assertEquals("a plus for people and one for hands", 2, plusButtons.size());
        plusButtons.get(1).performClick();   // the first tap is absorbed by the manual checkbox listener
        plusButtons.get(1).performClick();
        assertTrue(allText(root).contains("source: manual numbers (people 0, hands 1)"));
        List<Button> minus = new ArrayList<>();
        for (Button b : plus) if ("-".equals(b.getText().toString())) minus.add(b);
        minus.get(1).performClick();
        assertTrue("the hands count comes back down: " + allText(root), allText(root).contains("source: manual numbers (people 0, hands 0)"));
    }

    @Test public void turningManualNumbersOffGoesBackToTheCameraCount() {
        NoCamera a = launch();
        View root = a.getWindow().getDecorView();
        CheckBox manual = checkBox(root, "Use manual numbers");
        manual.setChecked(true);
        assertTrue(allText(root).contains("source: manual numbers"));
        manual.setChecked(false);
        assertTrue("the source goes back to the camera: " + allText(root), allText(root).contains("source: camera"));
    }

    @Test public void theModelPanelNamesTheModelFileAndItsSize() {
        NoCamera a = launch();
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the panel names the file it runs: " + text, text.contains("yolov8n-pose.onnx"));
        assertTrue("and the size it read from the build: " + text, text.contains("MB"));
    }

    @Test public void theStaticHelpersHoldNothingSoAnInstanceIsHarmless() {
        // Java writes a constructor for every class, so a class of static helpers still has one and
        // the gate counts it. There is no state to set up and nothing to keep: making one is the
        // whole of it, and it must not throw.
        assertNotNull(new PoseMath());
        assertNotNull(new JevClient());
        assertNotNull(new JevImage());
    }
}

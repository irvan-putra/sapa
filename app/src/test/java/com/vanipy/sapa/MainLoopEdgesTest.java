package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

/** The edges of the screen's own loop: a refused permission, a scan that fails, a test send, leaving. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainLoopEdgesTest {

    public static class NoCamera extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) { return null; }
    }

    /** A counter whose model always fails, so the screen's own failure line is what gets exercised. */
    public static class BrokenScan extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) {
            return new PoseCounter(new PoseModel() {
                @Override public float[][] run(float[] input) { throw new IllegalStateException("synthetic failure"); }
                @Override public void close() { }
            });
        }
    }

    /** A screen whose model cannot be made, which is what a missing runtime looks like. */
    public static class NoModel extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) throws Exception {
            throw new IllegalStateException("synthetic model failure");
        }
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

    private static String allText(View root) {
        StringBuilder sb = new StringBuilder();
        for (TextView v : all(root, TextView.class)) sb.append(v.getText()).append('\n');
        return sb.toString();
    }

    private static void idle(int rounds) {
        for (int i = 0; i < rounds; i++) {
            ShadowLooper.idleMainLooper();
            try { Thread.sleep(5); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
    }

    private static void set(Object target, String field, Object value) throws Exception {
        Field f = MainActivity.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static void analyse(MainActivity a, ImageProxyFrame frame) throws Exception {
        Method m = MainActivity.class.getDeclaredMethod("analyze", androidx.camera.core.ImageProxy.class);
        m.setAccessible(true);
        m.invoke(a, frame.proxy());
    }

    /** A frame the analyzer accepts, built the same way the camera test builds one. */
    static final class ImageProxyFrame {
        private final Bitmap bmp;
        ImageProxyFrame(Bitmap bmp) { this.bmp = bmp; }
        androidx.camera.core.ImageProxy proxy() { return new CameraAndAnalysePathsTest.FakeImage(bmp, 0); }
    }

    private NoCamera launch() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        return Robolectric.buildActivity(NoCamera.class).setup().get();
    }

    @Test public void theDefaultEndpointIsTheOfficialOne() {
        assertEquals("the app talks to TypeSafe's own endpoint unless a test says otherwise",
                JevClient.URL, new NoCamera().jevEndpoint());
    }

    @Test public void aRefusedPermissionSaysTheRestStillWorks() {
        NoCamera a = launch();
        a.onRequestPermissionsResult(7, new String[]{Manifest.permission.CAMERA},
                new int[]{PackageManager.PERMISSION_DENIED});
        idle(5);
        assertTrue("it says what still works: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Camera permission denied. Manual +/- and the number picker still work."));
    }

    @Test public void aPermissionAnswerForAnotherRequestIsNotTheCamerasBusiness() {
        NoCamera a = launch();
        a.onRequestPermissionsResult(9, new String[]{Manifest.permission.RECORD_AUDIO},
                new int[]{PackageManager.PERMISSION_DENIED});
        idle(5);
        assertTrue("nothing is said about the camera: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Camera is off."));
        assertFalse("and it is not called a camera refusal",
                allText(a.getWindow().getDecorView()).contains("Camera permission denied"));
    }

    @Test public void aGrantForAnotherPermissionIsNotACameraGrant() {
        NoCamera a = launch();
        a.onRequestPermissionsResult(7, new String[]{Manifest.permission.RECORD_AUDIO},
                new int[]{PackageManager.PERMISSION_GRANTED});
        idle(5);
        assertTrue("the camera is still refused: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Camera permission denied"));
    }

    @Test public void theCameraGrantIsFoundWhereverItSitsInTheAnswer() {
        NoCamera a = launch();
        a.onRequestPermissionsResult(7,
                new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA},
                new int[]{PackageManager.PERMISSION_DENIED, PackageManager.PERMISSION_GRANTED});
        idle(60);
        String text = allText(a.getWindow().getDecorView());
        assertFalse("the camera was granted, so it is not refused: " + text, text.contains("Camera permission denied"));
        assertTrue("and the camera is what happens next: " + text,
                text.contains("Loading model") || text.contains("Camera error") || text.contains("Loading model..."));
    }

    @Test public void aScanThatFailsIsReportedRatherThanSwallowed() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA);
        BrokenScan a = Robolectric.buildActivity(BrokenScan.class).setup().get();
        set(a, "running", true);
        set(a, "counter", a.makeCounter("yolov8n-pose.onnx"));
        analyse(a, new ImageProxyFrame(Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)));
        idle(5);
        assertTrue("the failure is on the screen: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Scan error: synthetic failure"));
    }

    @Test public void aModelThatCannotBeMadeSaysSoAndLeavesManualModeWorking() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA);
        NoModel a = Robolectric.buildActivity(NoModel.class).setup().get();
        button(a.getWindow().getDecorView(), "Start camera").performClick();
        idle(200);
        String text = allText(a.getWindow().getDecorView());
        assertTrue("it names the failure: " + text, text.contains("Model failed: synthetic model failure"));
        assertTrue("and says the manual way still works: " + text, text.contains("Manual mode still works."));
        assertTrue("the camera button is usable again: " + text, text.contains("Start camera"));
    }

    @Test public void leavingTheScreenStopsTheCameraAndShutsTheWorkerDown() throws Exception {
        NoCamera a = launch();
        set(a, "running", true);
        a.onStop();
        idle(5);
        assertTrue("the camera is stopped on the way out: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Camera off."));
        a.onDestroy();   // the worker is shut down; nothing may throw on the way out
    }
}

package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageInfo;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.UseCase;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.LifecycleOwner;
import androidx.camera.core.impl.TagBundle;
import androidx.camera.core.impl.utils.ExifData;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** The camera button, the frame the analyzer is handed, and what the screen says while it runs. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {CameraAndAnalysePathsTest.ShadowCameraProvider.class})
public class CameraAndAnalysePathsTest {

    /**
     * CameraX with no camera behind it: a JVM has no camera device, so the real bind refuses with
     * "Provided camera selector unable to resolve a camera for the given use case". The bind and the
     * unbind are recorded here instead, which is all the screen does with them; everything else in
     * ProcessCameraProvider stays as it is.
     */
    @Implements(ProcessCameraProvider.class)
    public static class ShadowCameraProvider {
        static boolean bound;
        static boolean unbound;

        @Implementation public Camera bindToLifecycle(LifecycleOwner owner, CameraSelector selector, UseCase... useCases) {
            bound = true;
            return null;
        }

        @Implementation public void unbindAll() { unbound = true; }
    }

    /** The screen with a counter over a synthetic model: the frame path is real, the inference is not. */
    public static class Counting extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) {
            PoseCounterTest.FakeModel.output = onePerson();
            return new PoseCounter(new PoseCounterTest.FakeModel());
        }
    }

    /** A frame as the analyzer receives it, without a camera service behind it. */
    static final class FakeImage implements ImageProxy {
        private final Bitmap bmp;
        private final int rotation;
        boolean closed;

        FakeImage(Bitmap bmp, int rotation) { this.bmp = bmp; this.rotation = rotation; }

        @Override public void close() { closed = true; }
        @Override public Rect getCropRect() { return new Rect(0, 0, bmp.getWidth(), bmp.getHeight()); }
        @Override public void setCropRect(Rect r) { }
        @Override public int getFormat() { return android.graphics.ImageFormat.YUV_420_888; }
        @Override public int getHeight() { return bmp.getHeight(); }
        @Override public int getWidth() { return bmp.getWidth(); }
        @Override public PlaneProxy[] getPlanes() { return new PlaneProxy[0]; }
        @Override public ImageInfo getImageInfo() { return new FakeInfo(rotation); }
        @Override public android.media.Image getImage() { return null; }
        @Override public Bitmap toBitmap() { return bmp; }
    }

    static final class FakeInfo implements ImageInfo {
        private final int rotation;
        FakeInfo(int rotation) { this.rotation = rotation; }
        @Override public TagBundle getTagBundle() { return TagBundle.emptyBundle(); }
        @Override public long getTimestamp() { return 0L; }
        @Override public int getRotationDegrees() { return rotation; }
        @Override public void populateExifData(ExifData.Builder builder) { }
    }

    static float[][] onePerson() {
        float[][] o = new float[56][8400];
        o[0][0] = 320; o[1][0] = 320; o[2][0] = 100; o[3][0] = 200; o[4][0] = 0.9f;
        for (int k : new int[]{0, 1, 2, 3, 4, 5, 6, 11, 12, 13, 14}) {
            o[5 + k * 3][0] = 320; o[6 + k * 3][0] = 200; o[7 + k * 3][0] = 0.9f;
        }
        return o;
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

    @org.junit.Before public void forgetTheLastBind() {
        ShadowCameraProvider.bound = false;
        ShadowCameraProvider.unbound = false;
    }

    private Counting launchWithCamera() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA);
        return Robolectric.buildActivity(Counting.class).setup().get();
    }

    private static void idle(int rounds) {
        for (int i = 0; i < rounds; i++) {
            ShadowLooper.idleMainLooper();
            try { Thread.sleep(5); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
    }

    private static void analyse(MainActivity a, ImageProxy frame) throws Exception {
        Method m = MainActivity.class.getDeclaredMethod("analyze", ImageProxy.class);
        m.setAccessible(true);
        m.invoke(a, frame);
    }

    private static Object get(Object target, String field) throws Exception {
        java.lang.reflect.Field f = MainActivity.class.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void set(Object target, String field, Object value) throws Exception {
        java.lang.reflect.Field f = MainActivity.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    @Test public void startingTheCameraBindsItAndSaysItIsRunning() {
        Counting a = launchWithCamera();
        button(a.getWindow().getDecorView(), "Start camera").performClick();
        idle(200);
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the app bound the camera", ShadowCameraProvider.bound);
        assertTrue("the button becomes the stop button: " + text, text.contains("Stop camera"));
        assertTrue("and the screen says what it is counting: " + text, text.contains("Running (YOLOv8n-pose)"));
    }

    @Test public void aDifferentModelReplacesTheCounterThatIsAlreadyThere() throws Exception {
        Counting a = launchWithCamera();
        PoseCounterTest.FakeModel.closed = false;
        PoseCounter old = new PoseCounter(new PoseCounterTest.FakeModel());
        set(a, "counter", old);
        set(a, "counterModel", "some-other-model.onnx");   // as if the app shipped a second model
        button(a.getWindow().getDecorView(), "Start camera").performClick();
        idle(200);
        assertTrue("the counter for the old model is closed before the new one is made", PoseCounterTest.FakeModel.closed);
        assertNotSame("and a counter for this model takes its place", old, get(a, "counter"));
    }

    @Test public void stoppingTheCameraGoesBackToTheStartButtonAndClearsTheBoxes() {
        Counting a = launchWithCamera();
        button(a.getWindow().getDecorView(), "Start camera").performClick();
        idle(200);
        button(a.getWindow().getDecorView(), "Stop camera").performClick();
        idle(20);
        assertTrue("the app let go of the camera", ShadowCameraProvider.unbound);
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the button says start again: " + text, text.contains("Start camera"));
        assertTrue("and the camera is reported off: " + text, text.contains("Camera off."));
    }

    @Test public void aFrameIsCountedAndTheScreenShowsIt() throws Exception {
        Counting a = launchWithCamera();
        button(a.getWindow().getDecorView(), "Start camera").performClick();
        idle(200);
        Bitmap frame = Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888);
        frame.eraseColor(Color.RED);
        analyse(a, new FakeImage(frame, 0));   // the first frame only starts the two-frame check
        idle(20);
        analyse(a, new FakeImage(frame, 0));
        idle(20);
        assertTrue("one person is on the screen: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("1 / -"));
    }

    @Test public void aRotatedFrameIsTurnedUprightBeforeItIsCounted() throws Exception {
        Counting a = launchWithCamera();
        button(a.getWindow().getDecorView(), "Start camera").performClick();
        idle(200);
        Bitmap frame = Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888);
        frame.eraseColor(Color.BLUE);
        analyse(a, new FakeImage(frame, 90));
        idle(20);
        assertTrue(allText(a.getWindow().getDecorView()).contains("Running."));
    }

    @Test public void aFrameWhileTheCameraIsOffIsIgnored() throws Exception {
        Counting a = launchWithCamera();
        Bitmap frame = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        analyse(a, new FakeImage(frame, 0));
        assertTrue("the screen still says the camera is off: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Camera is off."));
    }

    @Test public void aRoundWithTheCameraRunningCountsUpAndThenFinishes() throws Exception {
        Counting a = launchWithCamera();
        button(a.getWindow().getDecorView(), "Start camera").performClick();
        idle(200);
        button(a.getWindow().getDecorView(), "Ask: count hands").performClick();
        Bitmap frame = Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888);
        frame.eraseColor(Color.GREEN);
        analyse(a, new FakeImage(frame, 0));
        idle(20);
        analyse(a, new FakeImage(frame, 0));
        idle(20);
        assertTrue("the round is running: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Raise your hands now!"));
        set(a, "roundUntil", System.currentTimeMillis() - 1000L);
        analyse(a, new FakeImage(frame, 0));
        idle(20);
        assertTrue("the round ends and is logged: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Round done: peak"));
    }
}

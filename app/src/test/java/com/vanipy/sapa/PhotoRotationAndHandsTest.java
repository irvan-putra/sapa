package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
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

/** A hand that is actually up, and a photo the phone has to turn upright before it counts it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhotoRotationAndHandsTest {

    /** A counter that remembers the frame it was handed, so a rotation can be proved. */
    static final class RecordingCounter extends PoseCounter {
        static int width, height;

        RecordingCounter() { super(new PoseCounterTest.FakeModel()); }

        @Override List<Person> count(Bitmap frame, boolean wide) throws Exception {
            width = frame.getWidth(); height = frame.getHeight();
            return super.count(frame, wide);
        }
    }

    /** The screen with a counter that records the frame, and a model that reports one raised hand. */
    public static class HandsUp extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) {
            PoseCounterTest.FakeModel.output = onePersonWithARaisedHand();
            return new RecordingCounter();
        }
    }

    /** One person with the left wrist well above the nose: a hand that is up. */
    static float[][] onePersonWithARaisedHand() {
        float[][] o = new float[56][8400];
        o[0][0] = 320; o[1][0] = 320; o[2][0] = 100; o[3][0] = 200; o[4][0] = 0.9f;
        for (int k : new int[]{0, 1, 2, 3, 4, 5, 6, 9, 11, 12, 13, 14}) {
            o[5 + k * 3][0] = 320; o[6 + k * 3][0] = 200; o[7 + k * 3][0] = 0.9f;
        }
        o[6 + 9 * 3][0] = 60;   // the left wrist sits well above the nose at 200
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

    private static void idle(int rounds) {
        for (int i = 0; i < rounds; i++) {
            ShadowLooper.idleMainLooper();
            try { Thread.sleep(5); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
    }

    private static void waitFor(View root, BooleanSupplier done, String what) {
        for (int i = 0; i < 400; i++) {
            ShadowLooper.idleMainLooper();
            if (done.getAsBoolean()) return;
            try { Thread.sleep(5); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        fail("the screen never showed " + what + "; it said: " + allText(root));
    }

    private static void set(Object target, String field, Object value) throws Exception {
        Field f = MainActivity.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    private HandsUp launch() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        return Robolectric.buildActivity(HandsUp.class).setup().get();
    }

    /** A JPEG the phone has to turn, written the way a camera would write it. */
    private static File jpegWithOrientation(int orientation) throws Exception {
        File f = File.createTempFile("rotated", ".jpg");
        Bitmap bmp = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(Color.GRAY);
        try (FileOutputStream out = new FileOutputStream(f)) { bmp.compress(Bitmap.CompressFormat.JPEG, 90, out); }
        android.media.ExifInterface exif = new android.media.ExifInterface(f.getAbsolutePath());
        exif.setAttribute(android.media.ExifInterface.TAG_ORIENTATION, String.valueOf(orientation));
        exif.saveAttributes();
        return f;
    }

    private static Intent pick(File f) {
        Intent data = new Intent();
        data.setData(Uri.fromFile(f));
        return data;
    }

    @Test public void aPhotoWithAHandUpSaysOneRaisedHand() {
        HandsUp a = launch();
        File f;
        try { f = jpegWithOrientation(1); } catch (Exception e) { throw new AssertionError(e); }
        a.onActivityResult(8, Activity.RESULT_OK, pick(f));
        View root = a.getWindow().getDecorView();
        waitFor(root, () -> allText(root).contains("On this phone, YOLO counts"), "the photo to be counted");
        assertTrue("the raised hand is counted: " + allText(root), allText(root).contains("1 raised hands"));
    }

    @Test public void aPhotoThePhoneMustTurnIsTurnedBeforeItIsCounted() throws Exception {
        for (int orientation : new int[]{3, 6, 8}) {
            HandsUp a = launch();
            a.onActivityResult(8, Activity.RESULT_OK, pick(jpegWithOrientation(orientation)));
            View root = a.getWindow().getDecorView();
            waitFor(root, () -> allText(root).contains("On this phone, YOLO counts"),
                    "the photo with orientation " + orientation + " to be counted");
            assertTrue("a photo stored sideways is counted after turning: orientation " + orientation,
                    RecordingCounter.width > 0 && RecordingCounter.height > 0);
            if (orientation == 6 || orientation == 8) {
                assertEquals("a quarter turn swaps the sides: orientation " + orientation,
                        480, RecordingCounter.width);
                assertEquals(320, RecordingCounter.height);
            } else {
                assertEquals("half a turn keeps the sides: orientation " + orientation, 320, RecordingCounter.width);
                assertEquals(480, RecordingCounter.height);
            }
        }
    }

    @Test public void aFrameWithAHandUpPutsOneOnTheScreen() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA);
        HandsUp a = Robolectric.buildActivity(HandsUp.class).setup().get();
        set(a, "running", true);
        set(a, "counter", a.makeCounter("yolov8n-pose.onnx"));
        Method analyse = MainActivity.class.getDeclaredMethod("analyze", androidx.camera.core.ImageProxy.class);
        analyse.setAccessible(true);
        Bitmap frame = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888);
        analyse.invoke(a, new CameraAndAnalysePathsTest.FakeImage(frame, 0));
        idle(10);
        analyse.invoke(a, new CameraAndAnalysePathsTest.FakeImage(frame, 0));
        idle(10);
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the hand that is up is on the screen: " + text, text.contains("1 / -"));
        assertEquals("and the hands line counts it", 1, get(a, "hands"));
    }

    private static Object get(Object target, String field) throws Exception {
        Field f = MainActivity.class.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(target);
    }
}

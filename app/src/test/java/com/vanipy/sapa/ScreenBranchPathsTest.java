package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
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
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

/**
 * The screen's remaining branches: the photo-pick guard operand by operand, a photo that cannot be
 * read, a big photo that has to be down-sampled, a freeze that arrives while a scan is running, the
 * Send-a-test button, and the key box when a key is already saved.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ScreenBranchPathsTest {

    public static class NoCamera extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) { return null; }
    }

    /** A counter whose model freezes the picture while the scan is still in flight. */
    public static class FreezingScan extends MainActivity {
        static MainActivity target;

        @Override protected PoseCounter makeCounter(String model) {
            return new PoseCounter(new PoseModel() {
                @Override public float[][] run(float[] input) {
                    try {
                        Field f = MainActivity.class.getDeclaredField("frozen");
                        f.setAccessible(true);
                        f.set(target, true);
                    } catch (Exception ignored) { }
                    return CameraAndAnalysePathsTest.onePerson();
                }
                @Override public void close() { }
            });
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

    private NoCamera launch() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        return Robolectric.buildActivity(NoCamera.class).setup().get();
    }

    private static Intent pick(File f) {
        Intent data = new Intent();
        data.setData(Uri.fromFile(f));
        return data;
    }

    private static File image(String name, int w, int h) throws Exception {
        File f = File.createTempFile(name, ".png");
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(Color.GRAY);
        try (FileOutputStream out = new FileOutputStream(f)) { bmp.compress(Bitmap.CompressFormat.PNG, 100, out); }
        return f;
    }

    @Test public void aPhotoAnswerThatIsNotAPhotoIsIgnoredEveryWayRound() throws Exception {
        NoCamera a = launch();
        String before = allText(a.getWindow().getDecorView());
        File f = image("synthetic", 40, 40);
        a.onActivityResult(9, Activity.RESULT_OK, pick(f));              // another request's answer
        a.onActivityResult(8, Activity.RESULT_CANCELED, pick(f));        // the picker was cancelled
        a.onActivityResult(8, Activity.RESULT_OK, null);                 // no data at all
        a.onActivityResult(8, Activity.RESULT_OK, new Intent());         // data with no picture in it
        idle(40);
        assertEquals("nothing on the screen moves: " + allText(a.getWindow().getDecorView()), before,
                allText(a.getWindow().getDecorView()));
    }

    @Test public void aPhotoThatCannotBeOpenedSaysSoAndSendsNothing() {
        NoCamera a = launch();
        File missing = new File(RuntimeEnvironment.getApplication().getCacheDir(), "not-there.png");
        a.onActivityResult(8, Activity.RESULT_OK, pick(missing));
        waitFor(a.getWindow().getDecorView(),
                () -> allText(a.getWindow().getDecorView()).contains("Could not read that photo"),
                "the unreadable-photo line");
        assertTrue("and it says nothing was sent",
                allText(a.getWindow().getDecorView()).contains("Nothing was sent."));
    }

    @Test public void aFileThatIsNotAPictureIsReportedRatherThanCounted() throws Exception {
        NoCamera a = launch();
        File notAnImage = File.createTempFile("synthetic", ".png");
        try (FileOutputStream out = new FileOutputStream(notAnImage)) { out.write("not a picture".getBytes("UTF-8")); }
        a.onActivityResult(8, Activity.RESULT_OK, pick(notAnImage));
        waitFor(a.getWindow().getDecorView(),
                () -> allText(a.getWindow().getDecorView()).contains("Could not read that photo"),
                "the unreadable-photo line");
    }

    @Test public void aBigPhotoIsDownSampledBeforeItIsRead() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        PhotoKeyAndPickPathsTest.Counting a = Robolectric.buildActivity(PhotoKeyAndPickPathsTest.Counting.class).setup().get();
        File big = image("big", 4000, 3000);
        a.onActivityResult(8, Activity.RESULT_OK, pick(big));
        waitFor(a.getWindow().getDecorView(),
                () -> allText(a.getWindow().getDecorView()).contains("On this phone, YOLO counts"),
                "the big photo to be counted");
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the big photo is read and counted, not refused: " + text, text.contains("On this phone, YOLO counts"));
    }

    @Test public void aFreezeThatArrivesDuringAScanKeepsThePictureThatWasThere() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA);
        FreezingScan a = Robolectric.buildActivity(FreezingScan.class).setup().get();
        FreezingScan.target = a;
        set(a, "running", true);
        set(a, "counter", a.makeCounter("yolov8n-pose.onnx"));
        Method analyse = MainActivity.class.getDeclaredMethod("analyze", androidx.camera.core.ImageProxy.class);
        analyse.setAccessible(true);
        analyse.invoke(a, new CameraAndAnalysePathsTest.FakeImage(
                Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888), 0));
        idle(5);
        assertTrue("the picture is frozen now", (Boolean) get(a, "frozen"));
        // a second frame, this time refused at the top because the picture is frozen
        analyse.invoke(a, new CameraAndAnalysePathsTest.FakeImage(
                Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888), 0));
        idle(5);
        assertNull("and the frame that arrived after the freeze is not kept", get(a, "lastFrame"));
    }

    private static Object get(Object target, String field) throws Exception {
        Field f = MainActivity.class.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(target);
    }

    @Test public void aTestSendUsesSampleNumbersAndSaysSo() throws Exception {
        try (JevClientTest.TinyServer server = new JevClientTest.TinyServer(200, JevSendPathsTest.ROUND_REPLY)) {
            Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
            JevSendPathsTest.JevScreen a = Robolectric.buildActivity(JevSendPathsTest.JevScreen.class).setup().get();
            a.endpoint = server.url();
            a.vault.save("SYNTHETIC-key");
            View root = a.getWindow().getDecorView();
            button(root, "Send a test").performClick();
            waitFor(root, () -> allText(root).contains("TEST with sample numbers"), "the test answer");
            assertTrue("the sample numbers are marked as a test: " + allText(root),
                    allText(root).contains("TEST with sample numbers: Jev: reaction strong"));
            assertFalse("and a test is not written into the round log",
                    allText(root).contains("Q1 Test question"));
        }
    }

    @Test public void theKeyBoxSaysWhenAKeyIsAlreadySaved() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        JevSendPathsTest.JevScreen a = Robolectric.buildActivity(JevSendPathsTest.JevScreen.class).setup().get();
        a.vault.save("SYNTHETIC-key");
        View root = a.getWindow().getDecorView();
        button(root, "Key settings (opens a private box)").performClick();
        android.app.Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        EditText field = null;
        for (EditText e : all(((androidx.appcompat.app.AlertDialog) dialog).getWindow().getDecorView(), EditText.class)) field = e;
        assertNotNull("the box has one field", field);
        assertEquals("the hint says a key is already there, without showing it",
                "A key is saved (hidden). Paste a new one to replace.", field.getHint().toString());
    }

    @Test public void aPhotoSentBeforeAnyCountShowsDashesWhereTheCountWouldBe() throws Exception {
        try (JevClientTest.TinyServer server = new JevClientTest.TinyServer(200, JevSendPathsTest.PHOTO_REPLY)) {
            Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
            JevSendPathsTest.JevScreen a = Robolectric.buildActivity(JevSendPathsTest.JevScreen.class).setup().get();
            a.endpoint = server.url();
            a.vault.save("SYNTHETIC-key");
            Method send = MainActivity.class.getDeclaredMethod("sendPhoto", Bitmap.class);
            send.setAccessible(true);
            send.invoke(a, Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888));
            View root = a.getWindow().getDecorView();
            waitFor(root, () -> allText(root).contains("Jev = photo sent at"), "the send note");
            assertTrue("with no on-phone count to show, both numbers are dashes: " + allText(root),
                    allText(root).contains("YOLO - people, - hands"));
        }
    }

    @Test public void aSecondPhotoReusesTheCounterTheFirstOneMade() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        PhotoKeyAndPickPathsTest.Counting a = Robolectric.buildActivity(PhotoKeyAndPickPathsTest.Counting.class).setup().get();
        View root = a.getWindow().getDecorView();
        set(a, "lastFrame", Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888));
        button(root, "Check camera frame").performClick();
        waitFor(root, () -> allText(root).contains("On this phone, YOLO counts"), "the first count");
        Object counter = get(a, "counter");
        button(root, "Check camera frame").performClick();
        idle(200);
        assertSame("the counter is made once and reused", counter, get(a, "counter"));
    }

    @Test public void aCameraAnswerThatIsShorterThanTheRequestIsNotAGrant() {
        NoCamera a = launch();
        a.onRequestPermissionsResult(7,
                new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA},
                new int[]{PackageManager.PERMISSION_GRANTED});
        idle(5);
        assertTrue("the camera has no answer in it, so it is not granted: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Camera permission denied"));
    }

    @Test public void startingTheCameraTwiceKeepsTheCounterItAlreadyHas() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA);
        CountingWithCamera a = Robolectric.buildActivity(CountingWithCamera.class).setup().get();
        View root = a.getWindow().getDecorView();
        button(root, "Start camera").performClick();
        idle(200);
        Object counter = get(a, "counter");
        assertNotNull("the first start makes the counter", counter);
        button(root, "Start camera").performClick();   // the bind fails without a camera, so this starts again
        idle(200);
        assertSame("the same model does not need a second counter", counter, get(a, "counter"));
    }

    @Test public void aFrameArrivingWhileTheLastOneIsStillBeingCountedIsDropped() throws Exception {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA);
        CountingWithCamera a = Robolectric.buildActivity(CountingWithCamera.class).setup().get();
        set(a, "running", true);
        set(a, "busy", true);
        set(a, "counter", a.makeCounter("yolov8n-pose.onnx"));
        Method analyse = MainActivity.class.getDeclaredMethod("analyze", androidx.camera.core.ImageProxy.class);
        analyse.setAccessible(true);
        analyse.invoke(a, new CameraAndAnalysePathsTest.FakeImage(
                Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888), 0));
        idle(5);
        assertNull("a frame that arrives mid-count is not kept", get(a, "lastFrame"));
        assertEquals("and it is not left busy forever", false, get(a, "busy"));
    }

    @Test public void aPickWhileTheCameraRunsButNothingIsSeenSaysNobodyIsThere() throws Exception {
        NoCamera a = launch();
        set(a, "running", true);
        View root = a.getWindow().getDecorView();
        button(root, "Everyone seen").performClick();
        assertTrue("nobody visible: " + allText(root), allText(root).contains("Nobody visible."));
    }

    @Test public void aPickWithoutAFrameStillNamesOneAndLeavesThePictureAlone() throws Exception {
        NoCamera a = launch();
        View root = a.getWindow().getDecorView();
        List<Person> people = new ArrayList<>();
        Person p = new Person();
        p.x0 = 0.1f; p.y0 = 0.1f; p.x1 = 0.2f; p.y1 = 0.4f; p.conf = 0.8f;
        people.add(p);
        set(a, "poses", people);
        set(a, "running", true);
        set(a, "lastFrame", null);
        button(root, "Everyone seen").performClick();
        assertTrue("it still picks one: " + allText(root), allText(root).contains("of 1 (everyone seen)"));
        assertNull("and there is no picture to freeze", get(a, "lastFrame"));
    }

    @Test public void leavingAScreenThatWasNotRunningChangesNothing() {
        NoCamera a = launch();
        a.onStop();
        idle(5);
        assertTrue("nothing is reported off that was never on: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Camera is off."));
    }

    /** A screen with a real counter over a synthetic model, for the camera paths. */
    public static class CountingWithCamera extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) {
            PoseCounterTest.FakeModel.output = CameraAndAnalysePathsTest.onePerson();
            return new PoseCounter(new PoseCounterTest.FakeModel());
        }
    }
}

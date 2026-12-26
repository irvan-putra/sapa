package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.content.DialogInterface;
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
 * The photo question without a network or a keystore, the key box, the end of a round, and the
 * random pick: what each one says and what it refuses to do.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhotoKeyAndPickPathsTest {

    /** The screen with a counter over a synthetic model, so a photo can be counted on the phone. */
    public static class Counting extends MainActivity {
        @Override protected PoseCounter makeCounter(String model) {
            PoseCounterTest.FakeModel.output = CameraAndAnalysePathsTest.onePerson();
            return new PoseCounter(new PoseCounterTest.FakeModel());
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

    private static CheckBox checkBox(View root, String prefix) {
        for (CheckBox c : all(root, CheckBox.class)) if (c.getText().toString().startsWith(prefix)) return c;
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

    private static Object invoke(Object target, String method) throws Exception {
        Method m = MainActivity.class.getDeclaredMethod(method);
        m.setAccessible(true);
        return m.invoke(target);
    }

    /** The key box the button opens, as the dialog the app actually shows. */
    private static androidx.appcompat.app.AlertDialog keyBox() {
        android.app.Dialog latest = ShadowDialog.getLatestDialog();
        assertNotNull("the key box opens", latest);
        assertTrue("it is the app's own dialog: " + latest, latest instanceof androidx.appcompat.app.AlertDialog);
        return (androidx.appcompat.app.AlertDialog) latest;
    }

    private Counting launch() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        return Robolectric.buildActivity(Counting.class).setup().get();
    }

    @Test public void aCameraFrameIsCountedOnThePhoneAndSendsNothingWhileTheToggleIsOff() throws Exception {
        Counting a = launch();
        set(a, "lastFrame", Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888));
        button(a.getWindow().getDecorView(), "Check camera frame").performClick();
        idle(200);
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the phone counts it: " + text, text.contains("On this phone, YOLO counts"));
        assertTrue("and says nothing was sent: " + text, text.contains("Turn on Send photos to Jev to also ask Jev."));
        assertTrue("the note line says the toggle is off: " + text, text.contains("Send photos to Jev is OFF, nothing sent"));
    }

    @Test public void theToggleOnWithoutAKeySendsNothing() throws Exception {
        Counting a = launch();
        set(a, "lastFrame", Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888));
        View root = a.getWindow().getDecorView();
        checkBox(root, "Send photos to Jev").setChecked(true);
        button(root, "Check camera frame").performClick();
        idle(200);
        assertTrue("it asks for a key instead of sending: " + allText(root),
                allText(root).contains("Save a TypeSafe key first. Nothing was sent."));
    }

    @Test public void aPhotoTooThinForJevIsRefusedBeforeAnythingIsCounted() throws Exception {
        Counting a = launch();
        set(a, "lastFrame", Bitmap.createBitmap(10, 5000, Bitmap.Config.ARGB_8888));
        View root = a.getWindow().getDecorView();
        checkBox(root, "Send photos to Jev").setChecked(true);
        button(root, "Check camera frame").performClick();
        idle(40);
        assertTrue("it says the shape does not fit: " + allText(root),
                allText(root).contains("That photo's shape is outside Jev's image limits. Nothing was sent."));
    }

    @Test public void theKeyBoxForgetsAKeyAndSaysSo() {
        Counting a = launch();
        View root = a.getWindow().getDecorView();
        button(root, "Key settings (opens a private box)").performClick();
        androidx.appcompat.app.AlertDialog dialog = keyBox();
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();   // Forget key
        idle(5);
        assertTrue("the screen says the key is gone: " + allText(root), allText(root).contains("Key removed."));
    }

    @Test public void anEmptyKeyBoxSavesNothingAndSaysSo() {
        Counting a = launch();
        View root = a.getWindow().getDecorView();
        button(root, "Key settings (opens a private box)").performClick();
        keyBox().getButton(DialogInterface.BUTTON_POSITIVE).performClick();   // Save, with the box empty
        idle(5);
        assertTrue("an empty box saves nothing: " + allText(root), allText(root).contains("No key entered. Nothing saved."));
    }

    @Test public void aFinishedRoundIsLoggedAndReported() throws Exception {
        Counting a = launch();
        View root = a.getWindow().getDecorView();
        checkBox(root, "Send round numbers to Jev").setChecked(true);   // switched on, but no key saved
        set(a, "peak", 3);
        set(a, "roundPeople", 12);
        invoke(a, "endRound");
        idle(5);
        String text = allText(root);
        assertTrue("the round is in the log: " + text, text.contains("3 hands / 12 people"));
        assertTrue("and the status line reports it: " + text, text.contains("Round done: peak 3 hands of 12 people."));
        assertTrue("with no key the insight is skipped, and it says so: " + text, text.contains("No key saved. Round insight skipped."));
    }

    @Test public void aPickFreezesOnOneBoxAndResumeLetsGo() throws Exception {
        Counting a = launch();
        View root = a.getWindow().getDecorView();
        List<Person> people = new ArrayList<>();
        people.add(person(0.1f, 0.1f, 0.2f, 0.4f, false));
        people.add(person(0.5f, 0.1f, 0.6f, 0.4f, true));
        set(a, "poses", people);
        set(a, "lastFrame", Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888));

        button(root, "Everyone seen").performClick();
        assertTrue("it names the box it picked: " + allText(root), allText(root).contains("of 2 (everyone seen)"));
        button(root, "Raised hands").performClick();
        assertTrue("only the raised hand can be picked: " + allText(root), allText(root).contains("of 1 (raised hands)"));
        button(root, "Resume").performClick();
        assertTrue("resume clears the pick: " + allText(root), allText(root).contains("-"));
    }

    @Test public void aPickWithNobodyThereSaysSo() throws Exception {
        Counting a = launch();
        View root = a.getWindow().getDecorView();
        set(a, "lastFrame", Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888));
        button(root, "Everyone seen").performClick();
        assertTrue("nobody seen: " + allText(root), allText(root).contains("Nobody visible."));
        button(root, "Raised hands").performClick();
        assertTrue("no hands up: " + allText(root), allText(root).contains("No raised hands right now."));
    }

    private static Person person(float x0, float y0, float x1, float y1, boolean raised) {
        Person p = new Person();
        p.x0 = x0; p.y0 = y0; p.x1 = x1; p.y1 = y1; p.raised = raised; p.conf = 0.8f;
        return p;
    }
}

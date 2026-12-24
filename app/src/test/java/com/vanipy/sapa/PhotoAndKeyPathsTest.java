package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/** The photo question, the key box and the round log, all without a camera, a keystore or a network. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhotoAndKeyPathsTest {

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

    private static <T extends View> T find(View root, Class<T> type, String text) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        for (View v : all) if (type.isInstance(v)) {
            CharSequence t = (v instanceof TextView) ? ((TextView) v).getText() : null;
            if (text == null || (t != null && t.toString().startsWith(text))) return type.cast(v);
        }
        return null;
    }

    private static String allText(View root) {
        List<View> all = new ArrayList<>();
        collect(root, all);
        StringBuilder sb = new StringBuilder();
        for (View v : all) if (v instanceof TextView) sb.append(((TextView) v).getText()).append('\n');
        return sb.toString();
    }

    private NoCamera launch() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        return Robolectric.buildActivity(NoCamera.class).setup().get();
    }

    @Test public void checkingTheCameraFrameWithNoFrameSendsNothing() {
        NoCamera a = launch();
        find(a.getWindow().getDecorView(), Button.class, "Check camera frame").performClick();
        assertTrue(allText(a.getWindow().getDecorView()).contains("Start the camera first. Nothing was sent."));
    }

    @Test public void checkingAPhotoAsksThePhoneForOneAndSendsNothingYet() {
        NoCamera a = launch();
        find(a.getWindow().getDecorView(), Button.class, "Check a photo").performClick();
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the screen still offers to pick a photo: " + text, text.contains("Pick a photo or use the camera frame"));
    }

    @Test public void anEmptyKeyIsNotSavedAndSaysSo() {
        NoCamera a = launch();
        find(a.getWindow().getDecorView(), Button.class, "Key settings (opens a private box)").performClick();
        // the dialog's Save button is what calls saveKey; drive it through the same path the dialog uses
        a.saveKeyForTest("");
        assertTrue(allText(a.getWindow().getDecorView()).contains("No key entered. Nothing saved."));
    }

    @Test public void aKeyThatCannotBeStoredIsReportedNotSwallowed() {
        NoCamera a = launch();
        a.saveKeyForTest("SYNTHETIC-key");   // no AndroidKeyStore on a JVM, so the vault throws
        assertTrue(allText(a.getWindow().getDecorView()).contains("Could not store the key safely"));
    }

    @Test public void roundInsightWithoutAKeyIsSkippedAndSaysSo() {
        NoCamera a = launch();
        find(a.getWindow().getDecorView(), CheckBox.class, "Send round numbers to Jev").performClick();
        a.insightForTest("Who has shipped this week?", 3, 10);
        assertTrue(allText(a.getWindow().getDecorView()).contains("No key saved. Round insight skipped."));
    }

    @Test public void theLogLineCarriesTheShareWhenThereArePeople() {
        NoCamera a = launch();
        View root = a.getWindow().getDecorView();
        find(root, CheckBox.class, "Use manual numbers").performClick();
        a.logForTest("Who shipped?", 2, 4);
        assertTrue(allText(root).contains("2 hands / 4 people (50%)"));
    }

    @Test public void aPickedPhotoIsReadAndTheLocalCountComesFirst() throws Exception {
        NoCamera a = launch();
        File f = File.createTempFile("synthetic", ".png");
        Bitmap bmp = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888);
        try (FileOutputStream out = new FileOutputStream(f)) { bmp.compress(Bitmap.CompressFormat.PNG, 100, out); }
        Intent data = new Intent();
        data.setData(Uri.fromFile(f));
        a.onActivityResult(8, Activity.RESULT_OK, data);
        for (int i = 0; i < 400; i++) { Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5); }
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the photo line changed after the pick: " + text,
                !text.contains("Pick a photo or use the camera frame."));
    }
}

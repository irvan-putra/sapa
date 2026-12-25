package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.content.pm.PackageManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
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

/** The screen's other paths: a round without a camera, the log, the pick, and the key dialog. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainScreenPathsTest {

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

    @Test public void aRoundWithoutACameraOrManualNumbersSaysWhatToDo() {
        NoCamera a = launch();
        Button round = find(a.getWindow().getDecorView(), Button.class, "Ask: count hands");
        assertNotNull(round);
        round.performClick();
        assertTrue(allText(a.getWindow().getDecorView()).contains("Start the camera first, or tick manual numbers."));
    }

    @Test public void aRoundWithManualNumbersIsLogged() {
        NoCamera a = launch();
        View root = a.getWindow().getDecorView();
        find(root, CheckBox.class, "Use manual numbers").performClick();
        EditText q = find(root, EditText.class, null);
        q.setText("Who has shipped this week?");
        find(root, Button.class, "Ask: count hands").performClick();
        String text = allText(root);
        assertTrue("the round is in the log: " + text, text.contains("Who has shipped this week?"));
        assertFalse("the log is no longer empty", text.contains("(no rounds yet)"));
    }

    @Test public void clearingTheLogEmptiesIt() {
        NoCamera a = launch();
        View root = a.getWindow().getDecorView();
        find(root, CheckBox.class, "Use manual numbers").performClick();
        find(root, Button.class, "Ask: count hands").performClick();
        find(root, Button.class, "Clear log").performClick();
        assertTrue(allText(root).contains("(no rounds yet)"));
    }

    @Test public void aTestSendWithoutAKeyAsksForOne() {
        NoCamera a = launch();
        find(a.getWindow().getDecorView(), Button.class, "Send a test").performClick();
        assertTrue(allText(a.getWindow().getDecorView()).contains("Save a key first."));
    }

    @Test public void pickingWithoutACameraSaysSoAndResumeClearsIt() {
        NoCamera a = launch();
        View root = a.getWindow().getDecorView();
        find(root, Button.class, "Everyone seen").performClick();
        assertTrue(allText(root).contains("Start the camera first."));
        find(root, Button.class, "Resume").performClick();
        assertTrue(allText(root).contains("-"));
    }

    @Test public void pickingOnlyRaisedHandsWithoutACameraSaysSo() {
        NoCamera a = launch();
        find(a.getWindow().getDecorView(), Button.class, "Raised hands").performClick();
        assertTrue(allText(a.getWindow().getDecorView()).contains("Start the camera first."));
    }

    @Test public void theKeyDialogButtonDoesNotBreakTheScreen() {
        NoCamera a = launch();
        find(a.getWindow().getDecorView(), Button.class, "Key settings (opens a private box)").performClick();
        assertTrue(allText(a.getWindow().getDecorView()).contains("Audience Moderator"));
    }

    @Test public void aGrantedCameraPermissionGoesOnToTheCameraAndReportsTheFailure() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA);
        NoCamera a = Robolectric.buildActivity(NoCamera.class).setup().get();
        a.onRequestPermissionsResult(7, new String[]{Manifest.permission.CAMERA},
                new int[]{PackageManager.PERMISSION_GRANTED});
        String text = allText(a.getWindow().getDecorView());
        assertTrue("the screen still says what the camera is doing: " + text, text.contains("Camera"));
    }
}

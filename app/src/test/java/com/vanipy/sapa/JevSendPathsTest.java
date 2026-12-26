package com.vanipy.sapa;

import static org.junit.Assert.*;
import android.Manifest;
import android.content.Context;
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

/**
 * The two optional Jev calls all the way through the screen: a photo sent and its reply shown next to
 * the on-phone count, a round's insight shown and logged, and both of them failing with a reason
 * instead of silence.
 *
 * The vault is replaced by one that keeps a key in memory (the Android Keystore is not on a JVM), and
 * the endpoint by a tiny server on this machine, so nothing here reaches the network.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class JevSendPathsTest {

    /** The real vault's job, in memory: the encryption itself is measured on a device. */
    static final class MemoryVault extends KeyVault {
        private String key;

        MemoryVault(Context c) { super(c); }

        @Override boolean has() { return key != null; }
        @Override void save(String secret) { key = secret; }
        @Override String load() { return key; }
        @Override void clear() { key = null; }
    }

    /** The screen with a counter that needs no native library, a vault in memory, and a local Jev. */
    public static class JevScreen extends MainActivity {
        MemoryVault vault;
        String endpoint = "http://127.0.0.1:1/never";

        // Made here rather than as a field: the screen has no context yet when its fields are built.
        @Override protected KeyVault makeVault() { vault = new MemoryVault(this); return vault; }
        @Override protected String jevEndpoint() { return endpoint; }
        @Override protected PoseCounter makeCounter(String model) {
            PoseCounterTest.FakeModel.output = CameraAndAnalysePathsTest.onePerson();
            return new PoseCounter(new PoseCounterTest.FakeModel());
        }
    }

    private static final String PHOTO_REPLY = "{\"answers\":{"
            + "\"people_count\":{\"choice\":\"n5\",\"probabilities\":{\"n5\":0.70}},"
            + "\"raised_hand_count\":{\"choice\":\"n2\",\"probabilities\":{\"n2\":0.60}}}}";

    private static final String ROUND_REPLY = "{\"answers\":{"
            + "\"audience_reaction\":{\"choice\":\"strong\",\"probabilities\":{\"strong\":0.90},\"confidence\":0.80},"
            + "\"follow_up_worth_it\":{\"noul\":0.20}}}";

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

    /** Waits for the screen to say what the background thread was going to make it say. */
    private static String waitFor(View root, BooleanSupplier done, String what) {
        for (int i = 0; i < 400; i++) {
            ShadowLooper.idleMainLooper();
            if (done.getAsBoolean()) return allText(root);
            try { Thread.sleep(5); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        fail("the screen never showed " + what + "; it said: " + allText(root));
        return allText(root);
    }

    private static void set(Object target, String field, Object value) throws Exception {
        Field f = MainActivity.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static void invoke(Object target, String method) throws Exception {
        Method m = MainActivity.class.getDeclaredMethod(method);
        m.setAccessible(true);
        m.invoke(target);
    }

    private JevScreen launch(JevClientTest.TinyServer server) {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.CAMERA);
        JevScreen a = Robolectric.buildActivity(JevScreen.class).setup().get();
        if (server != null) a.endpoint = server.url();
        a.vault.save("SYNTHETIC-key-not-a-real-one");
        return a;
    }

    @Test public void aPhotoIsSentAndTheReplyIsShownNextToTheOnPhoneCount() throws Exception {
        try (JevClientTest.TinyServer server = new JevClientTest.TinyServer(200, PHOTO_REPLY)) {
            JevScreen a = launch(server);
            set(a, "lastFrame", Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888));
            View root = a.getWindow().getDecorView();
            checkBox(root, "Send photos to Jev").setChecked(true);
            button(root, "Check camera frame").performClick();
            String text = waitFor(root, () -> allText(root).contains("Jev confidence:"), "Jev's reply");
            assertTrue("the reply is shown: " + text, text.contains("Jev confidence: people 0.70, hands 0.60"));
            assertTrue("and the note line says when it was sent: " + text, text.contains("Jev = photo sent at"));
            assertTrue("next to the same photo's on-phone count: " + text, text.contains("Same photo: YOLO"));
        }
    }

    @Test public void aPhotoJevCannotAnswerSaysWhyAndSaysNothingElse() throws Exception {
        try (JevClientTest.TinyServer server = new JevClientTest.TinyServer(500, "{}")) {
            JevScreen a = launch(server);
            set(a, "lastFrame", Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888));
            View root = a.getWindow().getDecorView();
            checkBox(root, "Send photos to Jev").setChecked(true);
            button(root, "Check camera frame").performClick();
            String text = waitFor(root, () -> allText(root).contains("Jev unavailable:"), "a reason");
            assertTrue("it says the photo could not be answered: " + text, text.contains("Jev unavailable for that photo."));
            assertTrue("and carries the reason: " + text, text.contains("Jev error HTTP 500."));
        }
    }

    @Test public void aRoundInsightIsShownAndWrittenIntoTheLog() throws Exception {
        try (JevClientTest.TinyServer server = new JevClientTest.TinyServer(200, ROUND_REPLY)) {
            JevScreen a = launch(server);
            View root = a.getWindow().getDecorView();
            checkBox(root, "Send round numbers to Jev").setChecked(true);
            set(a, "peak", 4);
            set(a, "roundPeople", 20);
            invoke(a, "endRound");
            String text = waitFor(root, () -> allText(root).contains("Jev: reaction strong"), "the insight");
            assertTrue("the insight is shown: " + text, text.contains("Jev: reaction strong (probability 0.90, confidence 0.80)"));
            assertTrue("and written under the round: " + text, text.contains("follow-up worth it 0.20"));
        }
    }

    @Test public void anInsightJevRefusesSaysWhyRatherThanGoingQuiet() throws Exception {
        try (JevClientTest.TinyServer server = new JevClientTest.TinyServer(401, "{}")) {
            JevScreen a = launch(server);
            View root = a.getWindow().getDecorView();
            checkBox(root, "Send round numbers to Jev").setChecked(true);
            set(a, "peak", 2);
            set(a, "roundPeople", 9);
            invoke(a, "endRound");
            String text = waitFor(root, () -> allText(root).contains("Jev unavailable:"), "a reason");
            assertTrue("it names the refusal: " + text, text.contains("Jev rejected the key (HTTP 401)."));
        }
    }

    @Test public void aKeyIsSavedThroughTheVaultTheScreenMakes() {
        JevScreen a = launch(null);
        a.vault.clear();
        a.saveKeyForTest("SYNTHETIC-key");
        assertTrue("the screen says the key is stored: " + allText(a.getWindow().getDecorView()),
                allText(a.getWindow().getDecorView()).contains("Key saved on this phone (encrypted)"));
        assertTrue("and the vault holds it", a.vault.has());
    }
}

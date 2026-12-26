package com.vanipy.sapa;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The counter the app builds for itself, on a device.
 *
 * Two lines in this repository can only be measured where the ONNX Runtime's native library loads:
 * MainActivity's own `makeCounter`, which constructs the model, and the PoseCounter constructor that
 * takes a Context and puts the model behind it. A JVM test replaces the first and cannot reach the
 * second, so this run measures them here, and the gate merges this report with the unit-test one.
 *
 * It also lets the real screen open once, which is where the model panel reads the asset's size and
 * the runtime's version - the two lookups a JVM can only ever see fail.
 */
@RunWith(AndroidJUnit4.class)
public class CounterAndModelPanelDeviceTest {

    @Test public void theAppBuildsItsOwnCounterAndCountsASyntheticFrame() throws Exception {
        final PoseCounter[] made = new PoseCounter[1];
        final Throwable[] failure = new Throwable[1];
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                try {
                    made[0] = activity.makeCounter("yolov8n-pose.onnx");
                } catch (Throwable t) {
                    failure[0] = t;
                }
            });
        }
        assertNull("the app's own counter factory must not throw: " + failure[0], failure[0]);
        assertNotNull("and it must give back a counter", made[0]);

        Bitmap frame = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888);
        frame.eraseColor(Color.GRAY);
        try {
            List<Person> people = made[0].count(frame, false);
            assertNotNull("a frame of plain grey gives a list, even if it is empty", people);
        } finally {
            made[0].close();
        }
    }
}

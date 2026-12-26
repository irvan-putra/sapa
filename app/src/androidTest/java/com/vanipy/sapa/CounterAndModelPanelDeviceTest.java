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
 *
 * The screen is taken out of the scenario and the factory is called from the test method itself,
 * which declares the exception: a catch inside the scenario's lambda would be a line no passing run
 * can reach, and this file is measured too.
 */
@RunWith(AndroidJUnit4.class)
public class CounterAndModelPanelDeviceTest {

    @Test public void theAppBuildsItsOwnCounterAndCountsASyntheticFrame() throws Exception {
        final MainActivity[] screen = new MainActivity[1];
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> screen[0] = activity);
            assertNotNull("the screen opens", screen[0]);

            PoseCounter counter = screen[0].makeCounter(MainActivity.MODEL);
            assertNotNull("the app's own factory gives back a counter", counter);
            try {
                Bitmap frame = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888);
                frame.eraseColor(Color.GRAY);
                List<Person> people = counter.count(frame, false);
                assertNotNull("a frame of plain grey gives a list, even if it is empty", people);
            } finally {
                counter.close();
            }
        }
    }
}

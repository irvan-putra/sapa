package com.vanipy.sapa;

import static org.junit.Assert.*;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The ONNX Runtime path, on a device, because that is the only place it can run: the runtime's
 * native library is not on a JVM's library path. The coverage gate merges this run's report with the
 * unit-test one, so these lines are measured rather than excused.
 *
 * The frame is plain grey: the point is that the model loads, runs, and gives back the shape the
 * decoder expects, not what it finds in a picture.
 */
@RunWith(AndroidJUnit4.class)
public class OnnxPoseModelDeviceTest {

    @Test public void theModelLoadsRunsAndClosesOnAGreyFrame() throws Exception {
        float[] input = new float[3 * PoseMath.S * PoseMath.S];
        Arrays.fill(input, 114f / 255f);
        try (OnnxPoseModel model = new OnnxPoseModel(
                InstrumentationRegistry.getInstrumentation().getTargetContext(), "yolov8n-pose.onnx")) {
            float[][] out = model.run(input);
            assertEquals("YOLOv8n-pose gives 56 rows", 56, out.length);
            assertEquals("and 8400 candidates", 8400, out[0].length);
        }
    }
}

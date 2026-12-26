package com.vanipy.sapa;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import android.content.Context;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * ONNX Runtime, and nothing else: the environment, the model session, one inference, and closing it.
 *
 * This class cannot run in a JVM test, because ONNX Runtime's native library is not on a JVM's
 * library path, so it is measured by the instrumented run on a device and the coverage gate merges
 * that report with the unit-test one. Everything about counting people lives in PoseCounter, which
 * a JVM test drives through a fake PoseModel.
 */
final class OnnxPoseModel implements PoseModel {
    private static final int S = PoseMath.S;
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final OrtSession session;

    OnnxPoseModel(Context ctx, String asset) throws Exception {
        byte[] model;
        try (InputStream in = ctx.getAssets().open(asset)) { model = in.readAllBytes(); }
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setIntraOpNumThreads(4);
        session = env.createSession(model, o);
    }

    @Override public float[][] run(float[] input) throws Exception {
        Map<String, OnnxTensor> inputs = new HashMap<>();
        try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), new long[]{1, 3, S, S})) {
            inputs.put(session.getInputNames().iterator().next(), t);
            try (OrtSession.Result res = session.run(inputs)) { return ((float[][][]) res.get(0).getValue())[0]; }
        }
    }

    @Override public void close() throws Exception { session.close(); }
}

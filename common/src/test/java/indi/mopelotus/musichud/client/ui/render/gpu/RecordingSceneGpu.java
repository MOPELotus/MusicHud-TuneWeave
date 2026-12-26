package indi.mopelotus.musichud.client.ui.render.gpu;

import indi.mopelotus.musichud.client.ui.render.pipeline.ScenePipeline;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Records resource identities and submission order without performing graphics operations. */
final class RecordingSceneGpu implements SceneGpuContext {
    final List<SceneDraw> draws = new ArrayList<>();
    boolean failNextDraw;

    private record Target(int width, int height, SceneTextureFormat format, AtomicBoolean closed) implements SceneGpuTexture {
        @Override public SceneTextureFormat actualFormat() { return format; }
        @Override public boolean isClosed() { return closed.get(); }
    }

    @Override public SceneGpuTexture createRenderTarget(String label, int width, int height, SceneTextureFormat format) {
        return new Target(width, height, format, new AtomicBoolean());
    }

    @Override public ScenePipeline pipeline(ScenePipelineKey key, SceneTextureFormat targetFormat) {
        return key::name;
    }

    @Override public void draw(SceneDraw draw) {
        if (failNextDraw) {
            failNextDraw = false;
            throw new IllegalStateException("Transient pass failure");
        }
        draws.add(draw);
    }

    @Override public SceneGpuTexture createNativeRenderTarget(String label, int width, int height, SceneTextureFormat format) {
        throw new AssertionError();
    }
    @Override public SceneMesh createMesh(String label, int vertexBytes, short[] indices) { throw new AssertionError(); }
    @Override public void updateMesh(SceneMesh mesh, ByteBuffer vertices) { throw new AssertionError(); }
    @Override public void drawIndexed(SceneIndexedDraw draw) { throw new AssertionError(); }
    @Override public void clear(SceneGpuTexture target, int argb) { throw new AssertionError(); }
    @Override public MainColorSource mainColorSource() { throw new AssertionError(); }
    @Override public void release(SceneGpuTexture texture) { ((Target) texture).closed().set(true); }
    @Override public void release(SceneMesh mesh) {}
    @Override public void close() {}
}

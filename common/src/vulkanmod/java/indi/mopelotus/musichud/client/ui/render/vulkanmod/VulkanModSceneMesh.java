package indi.mopelotus.musichud.client.ui.render.vulkanmod;

import indi.mopelotus.musichud.client.ui.render.gpu.SceneMesh;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/** Indexed mesh backed by VulkanMod's per-frame vertex/index buffers. */
final class VulkanModSceneMesh implements SceneMesh, AutoCloseable {
    private final VulkanModApi.Vertices vertices;
    private final VulkanModApi.Indices indices;
    private final int vertexBytes;
    private final int indexCount;
    private boolean closed;

    VulkanModSceneMesh(int vertexBytes, short[] indices) {
        this.vertexBytes = vertexBytes;
        this.indexCount = indices.length;
        ByteBuffer indexData = MemoryUtil.memAlloc(indices.length * Short.BYTES);
        try {
            for (short index : indices) {
                indexData.putShort(index);
            }
            indexData.flip();
            this.vertices = new VulkanModApi.Vertices(vertexBytes);
            try {
                this.indices = new VulkanModApi.Indices(indexData);
            } catch (Throwable failure) {
                vertices.close();
                throw failure;
            }
        } finally {
            MemoryUtil.memFree(indexData);
        }
    }

    void update(ByteBuffer data) {
        if (closed) throw new IllegalStateException("Mesh is closed");
        if (data.remaining() != vertexBytes) {
            throw new IllegalArgumentException("Mesh vertex size changed");
        }
        vertices.update(data);
    }

    VulkanModApi.Vertices vertices() {
        return vertices;
    }

    VulkanModApi.Indices indices() {
        return indices;
    }

    @Override
    public int indexCount() {
        return indexCount;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        vertices.close();
        indices.close();
    }
}

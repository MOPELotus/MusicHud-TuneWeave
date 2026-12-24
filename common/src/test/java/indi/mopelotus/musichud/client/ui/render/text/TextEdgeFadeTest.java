package indi.mopelotus.musichud.client.ui.render.text;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextEdgeFadeTest {
    @Test
    void leadingAndWrappedCopiesFadeInTheSameScreenSpace() {
        var color = GradientSpec.flat(0xC06688AA);
        var leading = TextEdgeFade.between(100, 180, 10, 10, 1, 1, 60, 2);
        var wrapped = TextEdgeFade.between(100, 180, 10, 10, 1, 1, 160, 2);
        assertEquals(0, vertexColor(color, leading, 20, 1) >>> 24);
        assertEquals(192, vertexColor(color, leading, 25, 1) >>> 24);
        assertEquals(96, vertexColor(color, leading, 57.5f, 1) >>> 24);
        assertEquals(96, vertexColor(color, wrapped, 7.5f, 1) >>> 24);
        assertEquals(0, vertexColor(color, wrapped, 10, 1) >>> 24);
        assertEquals(48, vertexColor(color, wrapped, 7.5f, .5f) >>> 24);
        assertEquals(192, color.sample(10f / 128) >>> 24);
    }

    private static int vertexColor(GradientSpec gradient, TextEdgeFade fade, float localX, float alpha) {
        AtomicInteger color = new AtomicInteger();
        VertexConsumer delegate = (VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setColor")) color.set((Integer) args[0]);
                    return proxy;
                });
        new GradientVertexConsumer(delegate, 0, 128, gradient, alpha, fade)
                .addVertex(new Matrix4f(), localX, 0, 0).setColor(-1);
        return color.get();
    }
}

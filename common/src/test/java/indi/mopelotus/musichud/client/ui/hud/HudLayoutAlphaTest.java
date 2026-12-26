package indi.mopelotus.musichud.client.ui.hud;

import indi.mopelotus.musichud.client.ui.render.SceneStyle;
import indi.mopelotus.musichud.client.ui.render.SceneRenderContext;
import indi.mopelotus.musichud.client.ui.render.pipeline.ByteBufferStd140Writer;
import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static org.junit.jupiter.api.Assertions.*;

class HudLayoutAlphaTest {
    @Test void childInheritsOpacityAndQueuedFramesRetainTheirOwnAlpha() {
        var base = new SceneStyle(0, 0, 152, 52, 8);
        var image = new SceneStyle(3, 3, 46, 46, 5) {
            @Override public AbsolutePosition calcAbsoluteCenterPosition(SceneRenderContext context) {
                return new AbsolutePosition(26, 26);
            }
        };
        image.setParent(base);
        base.setAlpha(.5f);
        image.setAlpha(.8f);
        var fading = capture(image);
        base.setAlpha(1f);
        var visible = capture(image);
        assertEquals(.4f, alpha(fading), .00001f);
        assertEquals(.8f, alpha(visible), .00001f);
        assertNotEquals(alpha(fading), alpha(visible));
        assertEquals(96, fading.capacity());
    }

    @Test void invalidOpacityCannotEscapeIntoShaderUniforms() {
        var layout = new SceneStyle(0, 0, 152, 52, 8);
        layout.setAlpha(Float.NaN);
        assertEquals(0f, layout.calcAbsoluteAlpha());
        layout.setAlpha(5);
        assertEquals(1f, layout.calcAbsoluteAlpha());
        layout.setAlpha(-2);
        assertEquals(0f, layout.calcAbsoluteAlpha());
    }

    @Test void invalidBuffersFailBeforeJomlWritesNativeMemory() {
        var matrix = new org.joml.Matrix4f();
        assertThrows(IllegalArgumentException.class,
                () -> ByteBufferStd140Writer.intoBuffer(ByteBuffer.allocate(64)).putMat4f(matrix));
        assertThrows(java.nio.BufferOverflowException.class,
                () -> ByteBufferStd140Writer.intoBuffer(ByteBuffer.allocateDirect(63)).putMat4f(matrix));
        assertThrows(java.nio.ReadOnlyBufferException.class,
                () -> ByteBufferStd140Writer.intoBuffer(ByteBuffer.allocateDirect(64).asReadOnlyBuffer()).putMat4f(matrix));
    }

    private static ByteBuffer capture(SceneStyle layout) {
        var bytes = ByteBuffer.allocateDirect(layout.getUBOSize()).order(ByteOrder.nativeOrder());
        layout.write(ByteBufferStd140Writer.intoBuffer(bytes));
        return bytes;
    }

    private static float alpha(ByteBuffer snapshot) {
        return snapshot.getFloat(76);
    }
}

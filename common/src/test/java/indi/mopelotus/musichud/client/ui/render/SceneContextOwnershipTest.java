package indi.mopelotus.musichud.client.ui.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;

class SceneContextOwnershipTest {
    @Test void creatingAnOffscreenContextCannotRedirectGameShaderLookups() {
        var game = RenderRuntime.getInstance().context();
        assertSame(game, SceneRenderContext.getCurrent());
        new SceneRenderContextImpl();
        assertSame(game, SceneRenderContext.getCurrent());
    }
}

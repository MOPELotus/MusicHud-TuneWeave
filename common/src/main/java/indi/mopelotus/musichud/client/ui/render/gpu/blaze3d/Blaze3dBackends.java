package indi.mopelotus.musichud.client.ui.render.gpu.blaze3d;

import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.opengl.GlDevice;
import indi.mopelotus.musichud.client.ui.render.gpu.blaze3d.gl.NeoForgeValidationBridge;

public final class Blaze3dBackends {

    private Blaze3dBackends() {
    }

    public static boolean isOpenGl(GpuDevice device) {
        if (device == null) return false;
        return NeoForgeValidationBridge.unwrapDevice(device) instanceof GlDevice;
    }


}

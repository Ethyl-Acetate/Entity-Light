// `EmptyScreen.java`: An invisible screen, so the test does not catch the mouse of the developer
package com.entitylight.selftest;

import com.mojang.blaze3d.matrix.MatrixStack;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.text.StringTextComponent;

final class EmptyScreen extends Screen {
    EmptyScreen() {
        super(new StringTextComponent(""));
    }

    /**
     * Draw nothing, the world should be visible on the screenshots
     */
    @Override
    public void render(MatrixStack stack, int mouseX, int mouseY, float partialTicks) {
    }

    /**
     * Keep the server running
     */
    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

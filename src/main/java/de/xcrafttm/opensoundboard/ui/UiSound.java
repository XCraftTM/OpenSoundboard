package de.xcrafttm.opensoundboard.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** Plays the vanilla UI click. */
public final class UiSound {

    private UiSound() {
    }

    public static void click() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            // 26.4 dropped the pitch-only overload; the one without arguments has the same pitch and volume.
            //? if >=26.4 {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK));
            //?} else {
            /*mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
            *///?}
        }
    }
}

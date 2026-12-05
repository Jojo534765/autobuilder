package io.github.jojo534765.autobuilder.mixin;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Gives the singleplayer navigator a normal client-input vector.
 * The builder never sends movement packets directly.
 */
@Mixin(ClientInput.class)
public interface ClientInputAccessor {
    @Accessor("moveVector")
    void autobuilder$setMoveVector(Vec2 movement);
}

package com.kinetibots.mixin;

import com.kinetibots.BotPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Real players move on their own client. Bots have no client, so the server must run their
 * physics (walking, jumping, gravity, knockback) itself.
 */
@Mixin(Entity.class)
public abstract class EntityAuthorityMixin {
    @Inject(method = "isLocalInstanceAuthoritative", at = @At("HEAD"), cancellable = true)
    private void kinetibots$serverRunsBots(CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        if (self instanceof BotPlayer) {
            cir.setReturnValue(!self.level().isClientSide());
        }
    }
}

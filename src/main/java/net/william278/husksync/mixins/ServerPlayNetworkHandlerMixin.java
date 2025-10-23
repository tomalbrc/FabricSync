/*
 * This file is part of HuskSync, licensed under the Apache License 2.0.
 *
 *  Copyright (c) William278 <will27528@gmail.com>
 *  Copyright (c) contributors
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package net.william278.husksync.mixins;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.william278.husksync.event.ItemDropCallback;
import net.william278.husksync.event.PlayerCommandCallback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Adapted from simplerauth (https://github.com/lolicode-org/simplerauth), which is licensed under the MIT License
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerPlayNetworkHandlerMixin {
    @Shadow
    public ServerPlayer player;

    @Unique
    private void sendToPlayer(Packet<?> packet) {
        this.player.connection.send(packet);
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"), cancellable = true)
    public void onPlayerAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (packet.getAction() == ServerboundPlayerActionPacket.Action.DROP_ITEM
                || packet.getAction() == ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS) {
            ItemStack stack = player.getItemInHand(InteractionHand.MAIN_HAND);
            InteractionResult result = ItemDropCallback.EVENT.invoker().interact(player, stack);

            if (result == InteractionResult.FAIL) {
                ci.cancel();
                sendToPlayer(new ClientboundContainerSetSlotPacket(
                        -2,
                        1,
                        player.getInventory().findSlotMatchingItem(stack),
                        stack
                ));
            }
        }
    }

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    public void onClickSlot(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        int slot = packet.slotNum();
        if (slot < 0) {
            return;
        }

        ItemStack stack = this.player.getInventory().getItem(slot);
        InteractionResult result = ItemDropCallback.EVENT.invoker().interact(player, stack);

        if (result == InteractionResult.FAIL) {
            ci.cancel();
            sendToPlayer(new ClientboundContainerSetSlotPacket(-2, 1, slot, stack));
            sendToPlayer(new ClientboundContainerSetSlotPacket(-1, 1, -1, ItemStack.EMPTY));
        }
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At("HEAD"), cancellable = true)
    public void onCreativeInventoryAction(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo ci) {
        int slot = packet.slotNum();
        if (slot < 0) {
            return;
        }

        ItemStack stack = this.player.getInventory().getItem(slot);
        InteractionResult result = ItemDropCallback.EVENT.invoker().interact(player, stack);

        if (result == InteractionResult.FAIL) {
            ci.cancel();
            sendToPlayer(new ClientboundContainerSetSlotPacket(-2, 1, slot, stack));
            sendToPlayer(new ClientboundContainerSetSlotPacket(-1, 1, -1, ItemStack.EMPTY));
        }
    }

    @Inject(method = "handleChatCommand", at = @At("HEAD"), cancellable = true)
    public void onCommandExecution(ServerboundChatCommandPacket packet, CallbackInfo ci) {
        InteractionResult result = PlayerCommandCallback.EVENT.invoker().interact(player, packet.command());

        if (result == InteractionResult.FAIL) {
            ci.cancel();
        }
    }

}

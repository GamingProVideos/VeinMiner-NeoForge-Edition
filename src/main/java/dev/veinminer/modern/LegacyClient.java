package dev.veinminer.modern;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid=VeinMiner.ID,value=Dist.CLIENT)
public final class LegacyClient {
    private static KeyMapping key;
    private static ClientPacketListener previous;
    private static Boolean sent;
    private static net.minecraft.client.player.LocalPlayer previousPlayer;
    @SubscribeEvent public static void register(RegisterKeyMappingsEvent event) {
        var category = new KeyMapping.Category(Identifier.fromNamespaceAndPath(VeinMiner.ID,"main"));
        event.registerCategory(category);
        key=new KeyMapping("key.veinminer.activate",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_GRAVE_ACCENT,category);
        event.register(key);
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        var connection=mc.getConnection();
        if (connection!=previous || mc.player!=previousPlayer) { previous=connection; previousPlayer=mc.player; sent=null; }
        if (connection==null || mc.player==null || key==null || !connection.hasChannel(KeyState.TYPE.id())) return;
        boolean down=mc.gui.screen()==null && ClientPreferences.active(ClientConfig.MODE.get(), key.isDown(), mc.player.isShiftKeyDown());
        if (sent==null || sent!=down) {
            connection.send(new ServerboundCustomPayloadPacket(new KeyState(down)));
            sent=down;
        }
    }
}

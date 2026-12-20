package immichscreenshots.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

/** Describes where the player is. Main thread only. */
final class GameDescription {

    private GameDescription() {}

    /** @return null outside a world */
    static String create() {
        Minecraft mc = Minecraft.getMinecraft();
        EntityClientPlayerMP player = mc.thePlayer;
        World world = mc.theWorld;
        if (player == null || world == null) return null;

        int x = MathHelper.floor_double(player.posX);
        int y = MathHelper.floor_double(player.boundingBox.minY);
        int z = MathHelper.floor_double(player.posZ);

        StringBuilder text = new StringBuilder("Minecraft");
        ServerData server = mc.func_147104_D();
        if (mc.isSingleplayer()) {
            line(
                text,
                "world",
                mc.getIntegratedServer()
                    .getWorldName());
        } else if (server != null) {
            line(text, "server", server.serverName + " (" + server.serverIP + ")");
        }
        line(text, "player", player.getCommandSenderName());
        line(text, "dimension", world.provider.getDimensionName() + " (" + world.provider.dimensionId + ")");
        line(text, "position", x + " / " + y + " / " + z);
        line(text, "biome", world.getBiomeGenForCoords(x, z).biomeName);
        return EnumChatFormatting.getTextWithoutFormattingCodes(text.toString());
    }

    private static void line(StringBuilder text, String name, String value) {
        text.append('\n')
            .append(I18n.format(ClientProxy.key("describe." + name)))
            .append(": ")
            .append(value);
    }
}

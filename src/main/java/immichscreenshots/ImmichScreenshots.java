package immichscreenshots;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

@Mod(
    modid = ImmichScreenshots.MODID,
    name = "Immich Screenshots",
    version = Tags.VERSION,
    acceptedMinecraftVersions = "[1.7.10]",
    // Client-only: servers neither need the mod nor get asked about it.
    acceptableRemoteVersions = "*",
    guiFactory = "immichscreenshots.client.GuiFactory")
public class ImmichScreenshots {

    public static final String MODID = "immichscreenshots";

    @SidedProxy(
        clientSide = "immichscreenshots.client.ClientProxy",
        serverSide = "immichscreenshots.ImmichScreenshots$Proxy")
    public static Proxy proxy;

    /** Does nothing on a dedicated server. */
    public static class Proxy {

        public void preInit(FMLPreInitializationEvent event) {}
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        proxy.preInit(event);
    }
}

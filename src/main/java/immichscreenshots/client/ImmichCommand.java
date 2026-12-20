package immichscreenshots.client;

import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.EnumChatFormatting;

/** The client-side /immich command. */
class ImmichCommand extends CommandBase {

    @Override
    public String getCommandName() {
        return "immich";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return ClientProxy.key("usage");
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        ClientProxy mod = ClientProxy.get();
        String action = args.length == 0 ? "settings" : args[0];
        switch (action) {
            case "settings":
                mod.openSettings();
                break;
            case "import":
                mod.startImport();
                break;
            case "retry":
                mod.queue()
                    .retryNow();
                showQueue(mod);
                break;
            case "status":
                showQueue(mod);
                break;
            default:
                mod.chat(EnumChatFormatting.GRAY, "usage");
        }
    }

    private static void showQueue(ClientProxy mod) {
        mod.chat(
            EnumChatFormatting.GRAY,
            "status",
            mod.queue()
                .size());
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        return args.length == 1 ? getListOfStringsMatchingLastWord(args, "settings", "import", "status", "retry")
            : null;
    }
}

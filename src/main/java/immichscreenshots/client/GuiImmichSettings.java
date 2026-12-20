package immichscreenshots.client;

import java.io.IOException;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;

import org.lwjgl.input.Keyboard;

import com.google.common.base.Strings;

import immichscreenshots.core.ImmichClient;
import immichscreenshots.core.Settings;

/** Settings screen, opened from the mod list or with /immich. */
public class GuiImmichSettings extends GuiScreen {

    private static final int WIDTH = 310;
    private static final int HEIGHT = 236;

    private static final int ENABLED = 0;
    private static final int DESCRIBE = 1;
    private static final int CHAT = 2;
    private static final int TEST = 3;
    private static final int IMPORT = 4;
    private static final int SAVE = 5;
    private static final int CANCEL = 6;

    private static final int WHITE = 0xFFFFFF;
    private static final int GRAY = 0xA0A0A0;
    private static final int GREEN = 0x55FF55;
    private static final int RED = 0xFF5555;

    private final GuiScreen parent;

    // Kept outside the widgets, because resizing the window creates new ones.
    private String url;
    private String apiKey;
    private String album;
    private boolean enabled;
    private boolean describe;
    private boolean chatMessages;

    private GuiTextField urlField;
    private GuiTextField keyField;
    private GuiTextField albumField;
    private GuiTextField[] fields = {};
    private GuiButton testButton;
    private int left;
    private int top;

    private String status = "";
    private int statusColor = WHITE;
    private boolean testing;
    private boolean linkMode;

    /** Forge calls this constructor for the mod list's "Config" button. */
    public GuiImmichSettings(GuiScreen parent) {
        this.parent = parent;
        Settings settings = ClientProxy.get()
            .settings();
        url = settings.address;
        apiKey = settings.apiKey;
        album = settings.album;
        enabled = settings.enabled;
        describe = settings.describe;
        chatMessages = settings.chatMessages;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        left = (width - WIDTH) / 2;
        top = Math.max(0, (height - HEIGHT) / 2);

        urlField = field(new LinkField(fontRendererObj, left + 1, top + 31, WIDTH - 2, 16), 400, url);
        keyField = field(new SecretField(fontRendererObj, left + 1, top + 63, WIDTH - 2, 16), 256, apiKey);
        albumField = field(new GuiTextField(fontRendererObj, left + 1, top + 95, WIDTH - 2, 16), 100, album);
        fields = new GuiTextField[] { urlField, keyField, albumField };
        updateLinkMode();

        buttonList.clear();
        buttonList.add(new GuiButton(ENABLED, left, top + 117, 100, 20, toggleText("enabled", enabled)));
        buttonList.add(new GuiButton(DESCRIBE, left + 105, top + 117, 100, 20, toggleText("describe", describe)));
        buttonList.add(new GuiButton(CHAT, left + 210, top + 117, 100, 20, toggleText("chat", chatMessages)));
        testButton = new GuiButton(TEST, left, top + 189, 152, 20, text("test"));
        testButton.enabled = !testing;
        buttonList.add(testButton);
        buttonList.add(new GuiButton(IMPORT, left + 158, top + 189, 152, 20, text("import")));
        buttonList.add(new GuiButton(SAVE, left, top + 213, 152, 20, text("save")));
        buttonList.add(new GuiButton(CANCEL, left + 158, top + 213, 152, 20, I18n.format("gui.cancel")));
    }

    private static GuiTextField field(GuiTextField field, int maxLength, String value) {
        field.setMaxStringLength(maxLength);
        field.setText(value);
        field.setCursorPositionZero();
        return field;
    }

    /** A shared link replaces the key and the album, so their fields are greyed out. */
    private void updateLinkMode() {
        linkMode = entered().isLink();
        keyField.setEnabled(!linkMode);
        albumField.setEnabled(!linkMode);
        if (linkMode) {
            keyField.setFocused(false);
            albumField.setFocused(false);
        }
    }

    private static String text(String name, Object... args) {
        return I18n.format(ClientProxy.key("gui." + name), args);
    }

    private static String toggleText(String name, boolean on) {
        return text(name) + ": " + I18n.format(on ? "options.on" : "options.off");
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        switch (button.id) {
            case ENABLED:
                enabled = !enabled;
                button.displayString = toggleText("enabled", enabled);
                break;
            case DESCRIBE:
                describe = !describe;
                button.displayString = toggleText("describe", describe);
                break;
            case CHAT:
                chatMessages = !chatMessages;
                button.displayString = toggleText("chat", chatMessages);
                break;
            case TEST:
                test();
                break;
            case IMPORT:
                if (save(true)) {
                    ClientProxy.get()
                        .startImport();
                    showStatus(GREEN, text("import_started"));
                }
                break;
            case SAVE:
                if (save(false)) mc.displayGuiScreen(parent);
                break;
            case CANCEL:
                mc.displayGuiScreen(parent);
                break;
            default:
        }
    }

    private Settings entered() {
        return new Settings(enabled, url, apiKey, album, describe, chatMessages);
    }

    /** Both fields may be left empty, but text that is not an address is never dropped silently. */
    private boolean save(boolean needCredentials) {
        Settings settings = entered();
        if (settings.serverUrl.isEmpty() && (needCredentials || !url.trim()
            .isEmpty())) {
            showStatus(RED, text("bad_url"));
            return false;
        }
        if (needCredentials && !settings.hasCredentials()) {
            showStatus(RED, text("no_key"));
            return false;
        }
        if (needCredentials && !settings.enabled) {
            showStatus(RED, I18n.format(ClientProxy.key("disabled")));
            return false;
        }
        ClientProxy.get()
            .saveSettings(settings);
        return true;
    }

    private void test() {
        Settings settings = entered();
        if (settings.serverUrl.isEmpty()) {
            showStatus(RED, text("bad_url"));
            return;
        }
        if (!settings.hasCredentials()) {
            showStatus(RED, text("no_key"));
            return;
        }
        testing = true;
        testButton.enabled = false;
        showStatus(WHITE, text("testing"));
        Thread thread = new Thread(() -> {
            int color = RED;
            String result;
            try {
                ImmichClient.ServerInfo info = new ImmichClient(settings).test();
                if (info.linkAlbum != null) {
                    color = GREEN;
                    result = text("test_link", info.version, info.linkAlbum);
                } else if (info.missingPermissions.isEmpty()) {
                    color = GREEN;
                    result = text("test_ok", info.version);
                } else {
                    result = text("test_permissions", String.join(", ", info.missingPermissions));
                }
            } catch (IOException e) {
                result = ClientProxy.describe(e)
                    .getUnformattedText();
            } catch (RuntimeException e) {
                ClientProxy.LOG.error("Connection test failed", e);
                result = e.toString();
            }
            int finalColor = color;
            String finalResult = result;
            ClientProxy.get()
                .onMainThread(() -> {
                    testing = false;
                    testButton.enabled = true;
                    showStatus(finalColor, finalResult);
                });
        }, "Immich connection test");
        thread.setDaemon(true);
        thread.start();
    }

    private void showStatus(int color, String message) {
        status = message;
        statusColor = color;
    }

    @Override
    protected void keyTyped(char character, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (keyCode == Keyboard.KEY_TAB) {
            focusNext();
            return;
        }
        for (GuiTextField field : fields) field.textboxKeyTyped(character, keyCode);
        url = urlField.getText();
        apiKey = keyField.getText();
        album = albumField.getText();
        updateLinkMode();
    }

    private void focusNext() {
        if (linkMode) {
            urlField.setFocused(true);
            return;
        }
        int next = 0;
        for (int i = 0; i < fields.length; i++) if (fields[i].isFocused()) next = (i + 1) % fields.length;
        for (int i = 0; i < fields.length; i++) fields[i].setFocused(i == next);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        super.mouseClicked(mouseX, mouseY, button);
        for (GuiTextField field : fields) field.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void updateScreen() {
        for (GuiTextField field : fields) field.updateCursorCounter();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "Immich Screenshots", width / 2, top + 4, WHITE);
        drawString(fontRendererObj, text("url"), left, top + 20, GRAY);
        drawString(fontRendererObj, text("key"), left, top + 52, GRAY);
        drawString(fontRendererObj, text("album"), left, top + 84, GRAY);
        for (GuiTextField field : fields) field.drawTextBox();

        String help = !status.isEmpty() ? status
            : linkMode ? text("link_mode") : text("permissions", String.join(", ", ImmichClient.PERMISSIONS));
        int y = top + 143;
        int lines = 0;
        for (Object line : fontRendererObj.listFormattedStringToWidth(help, WIDTH)) {
            if (lines++ == 4) break;
            fontRendererObj.drawStringWithShadow((String) line, left, y, status.isEmpty() ? GRAY : statusColor);
            y += 10;
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    /** Hides the secret part of a shared link, which lets anyone into the album. */
    private static class LinkField extends SecretField {

        LinkField(FontRenderer font, int x, int y, int width, int height) {
            super(font, x, y, width, height);
        }

        @Override
        String mask(String text) {
            int start = Math.max(text.indexOf("/share/") + 7, text.indexOf("/s/") + 3);
            return start <= 7 ? text : text.substring(0, start) + Strings.repeat("*", text.length() - start);
        }
    }

    /** Draws asterisks, so the key does not show up on streams or in the screenshots themselves. */
    private static class SecretField extends GuiTextField {

        SecretField(FontRenderer font, int x, int y, int width, int height) {
            super(font, x, y, width, height);
        }

        @Override
        public void drawTextBox() {
            String secret = getText();
            int cursor = getCursorPosition();
            int selection = getSelectionEnd();
            show(mask(secret), cursor, selection);
            super.drawTextBox();
            show(secret, cursor, selection);
        }

        String mask(String text) {
            return Strings.repeat("*", text.length());
        }

        private void show(String text, int cursor, int selection) {
            setText(text);
            setCursorPosition(cursor);
            setSelectionPos(selection);
        }
    }
}

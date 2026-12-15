package de.xcrafttm.opensoundboard.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import com.sun.net.httpserver.HttpServer;
import de.xcrafttm.opensoundboard.OpenSoundboardClient;
import de.xcrafttm.opensoundboard.config.SoundboardConfig;
import de.xcrafttm.opensoundboard.config.WheelLayoutConfig;
import de.xcrafttm.opensoundboard.screens.DownloaderScreen;
import de.xcrafttm.opensoundboard.screens.SongPickerScreen;
import de.xcrafttm.opensoundboard.screens.SoundWheelOverlay;
import de.xcrafttm.opensoundboard.screens.SoundboardConfigScreen;
import de.xcrafttm.opensoundboard.screens.SoundboardScreen;
import de.xcrafttm.opensoundboard.screens.WheelLayoutEditorScreen;
import de.xcrafttm.opensoundboard.tools.Keys;
import de.xcrafttm.opensoundboard.tools.McCompat;
import de.xcrafttm.opensoundboard.tools.SoundLibrary;
import de.xcrafttm.opensoundboard.tools.SoundboardAudioSystem;
import de.xcrafttm.opensoundboard.tools.VoiceBackend;
import de.xcrafttm.opensoundboard.tools.YouTubeSearchManager;
import de.xcrafttm.opensoundboard.tools.YtDlpManager;
import de.xcrafttm.opensoundboard.ui.Thumbnails;
import de.xcrafttm.opensoundboard.ui.widgets.Button;
import de.xcrafttm.opensoundboard.ui.widgets.Choice;
import de.xcrafttm.opensoundboard.ui.widgets.RangeSlider;
import de.xcrafttm.opensoundboard.ui.widgets.Toggle;
import de.xcrafttm.opensoundboard.ui.widgets.ScrollList;
import de.xcrafttm.opensoundboard.ui.widgets.TextField;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static de.xcrafttm.opensoundboard.gametest.TestSounds.*;

/**
 * End-to-end tests that drive the real client: they open the mod's screens, click and type like a
 * player, check the results, and take screenshots of every screen in both interface styles. Run
 * with {@code gradlew :<version>:runClientGameTest}; the screenshots and a report land in the
 * test run directory (see {@link Report}).
 */
public class OpenSoundboardGameTest implements FabricClientGameTest {

    @Override
    public void runTest(ClientGameTestContext ctx) {
        Report report = new Report(ctx);

        report.section("Setup", () -> {
            TestSounds.createLibrary(OpenSoundboardClient.soundDir.toPath());
            ctx.runOnClient(c -> {
                // A test window can lose focus (e.g. clicking another window while watching). That
                // would pause the singleplayer server, and Fabric's test framework can then hang
                // forever when the test leaves the world.
                c.options.pauseOnLostFocus = false;
                SoundboardConfig.data.setVanillaComponents(false);
                SoundboardConfig.data.setSingleSongAtATime(true);
                SoundboardConfig.data.setKeybindMode("play_stop");
                SoundboardConfig.data.setWheelCustomLayout(false);
                SoundboardConfig.save();
            });
            report.info("Test library: 5 sounds in the root folder, 2 in Games/, 1 in Games/Retro/ (generated silent MP3s)");
            Ui.setWindow(ctx, 1280, 720, 2);
            report.info("Window 1280x720 at GUI scale 2 (the \"Small window\" section covers the default size)");
        });
        report.section("Main screen", () -> mainScreen(ctx, report));
        report.section("Search bar: click and type", () -> searchBar(ctx, report));
        report.section("Search bar: typing anywhere", () -> typeAnywhere(ctx, report));
        report.section("Playback", () -> playback(ctx, report));
        report.section("Random pitch", () -> randomPitch(ctx, report));
        report.section("Folders and same-named sounds", () -> folders(ctx, report));
        report.section("Keybind capture", () -> keybindCapture(ctx, report));
        report.section("Settings", () -> settings(ctx, report));
        report.section("Downloader", () -> downloader(ctx, report));
        report.section("Wheel editor and song picker", () -> wheelEditor(ctx, report));
        report.section("Vanilla style", () -> vanillaStyle(ctx, report));
        report.section("Small window", () -> smallWindow(ctx, report));
        // Last on purpose: leaving the world is where Fabric's test framework can hang (see inWorld).
        report.section("In a world: keybinds and the sound wheel", () -> inWorld(ctx, report));

        ctx.runOnClient(c -> SoundboardAudioSystem.stopAll());
        ctx.setScreen(net.minecraft.client.gui.screens.TitleScreen::new); // the framework requires ending here
        ctx.waitTick();
        report.finish();
    }

    // ---------------------------------------------------------------- scenarios

    private static void mainScreen(ClientGameTestContext ctx, Report report) {
        openSoundboard(ctx);
        report.check("The soundboard screen opens", Ui.screen(ctx) instanceof SoundboardScreen);
        int rows = ctx.computeOnClient(c -> list(c).rowCount());
        report.check("The root list shows the Games folder, a divider, and the 5 root sounds", rows == ROOT_ROWS, rows);
        String output = ctx.computeOnClient(c -> {
            VoiceBackend backend = SoundboardAudioSystem.activeBackend();
            return backend == null ? "none" : backend.id();
        });
        report.check("Without a voice chat server, sounds play locally", "local".equals(output), output);
        report.screenshot("Soundboard (modern style)");
    }

    private static void searchBar(ClientGameTestContext ctx, Report report) {
        openSoundboard(ctx);
        Ui.click(ctx, ctx.computeOnClient(OpenSoundboardGameTest::searchField));
        report.check("Clicking the search bar focuses it", ctx.computeOnClient(c -> searchField(c).isFocused()));
        Boolean textInput = Ui.textInputEnabled(ctx);
        if (textInput == null) report.info("This version has no text input switch to check (GLFW always delivers typed characters)");
        else report.check("OS text input (SDL on 26.3, IME on 26.1/26.2) is on while the search bar is focused", textInput);

        ctx.getInput().typeChars("air");
        ctx.waitTick();
        String text = ctx.computeOnClient(c -> searchField(c).getText());
        report.check("Typed text appears in the search bar", "air".equals(text), text);
        List<String> results = resultKeys(ctx);
        report.check("Searching \"air\" finds only Airhorn", results.equals(List.of(AIRHORN)), results);
        report.screenshot("Search bar with typed text");

        for (int i = 0; i < 3; i++) ctx.getInput().pressKey(InputConstants.KEY_BACKSPACE);
        text = ctx.computeOnClient(c -> searchField(c).getText());
        report.check("Backspace deletes the typed text", text.isEmpty(), text);
    }

    private static void typeAnywhere(ClientGameTestContext ctx, Report report) {
        openSoundboard(ctx);
        report.check("Nothing is focused when the screen opens", !ctx.computeOnClient(c -> searchField(c).isFocused()));
        Boolean textInput = Ui.textInputEnabled(ctx);
        if (textInput != null) report.check("OS text input is on, so typing anywhere can start a search", textInput);

        ctx.getInput().typeChars("bru");
        ctx.waitTick();
        String text = ctx.computeOnClient(c -> searchField(c).getText());
        report.check("Typing without clicking goes into the search bar", "bru".equals(text), text);
        report.check("...and focuses it", ctx.computeOnClient(c -> searchField(c).isFocused()));
        List<String> results = resultKeys(ctx);
        report.check("Searching \"bru\" finds only Bruh", results.equals(List.of(BRUH)), results);
        report.screenshot("Typing anywhere starts a search");
    }

    private static void playback(ClientGameTestContext ctx, Report report) {
        openSoundboard(ctx);
        ctx.getInput().typeChars("long");
        ctx.waitTick();
        ctx.getInput().pressKey(InputConstants.KEY_RETURN);
        boolean started = Ui.waitUntil(ctx, 200, c -> playing(LONG_SONG) && !loading(LONG_SONG));
        report.check("Enter plays the first search result", started);
        ctx.waitTicks(20);
        report.screenshot("Playing a sound");

        ctx.getInput().pressKey(InputConstants.KEY_RETURN);
        report.check("Enter again stops it", Ui.waitUntil(ctx, 20, c -> !playing(LONG_SONG)));

        // Start and stop before the decode finishes: before the fix it started playing anyway.
        ctx.runOnClient(c -> {
            File song = SoundLibrary.find(LONG_SONG);
            SoundboardAudioSystem.toggle(song);
            SoundboardAudioSystem.toggle(song);
        });
        ctx.waitTicks(60);
        report.check("Starting and immediately stopping a sound leaves it stopped", !ctx.computeOnClient(c -> playing(LONG_SONG)));

        // Two quick plays: before the fix both copies played on top of each other.
        ctx.runOnClient(c -> {
            File song = SoundLibrary.find(LONG_SONG);
            SoundboardAudioSystem.play(song);
            SoundboardAudioSystem.play(song);
        });
        Ui.waitUntil(ctx, 200, c -> !loading(LONG_SONG));
        int copies = ctx.computeOnClient(c -> activeCopies(LONG_SONG));
        report.check("Playing a sound twice quickly gives one copy, not two", copies == 1, copies);

        // Single song at a time, with both decodes running at once.
        ctx.runOnClient(c -> {
            SoundboardAudioSystem.stopAll();
            SoundboardAudioSystem.play(SoundLibrary.find(LONG_SONG));
            SoundboardAudioSystem.play(SoundLibrary.find(APPLAUSE));
        });
        Ui.waitUntil(ctx, 200, c -> !loading(LONG_SONG) && !loading(APPLAUSE));
        boolean onlyLast = ctx.computeOnClient(c -> playing(APPLAUSE) && !playing(LONG_SONG));
        report.check("\"Single song at a time\" keeps only the last sound, even when both were still loading", onlyLast);
        ctx.runOnClient(c -> SoundboardAudioSystem.stopAll());
    }

    private static void randomPitch(ClientGameTestContext ctx, Report report) {
        // Off by default: no pitch row on the main screen, and sounds keep their pitch.
        report.check("Random pitch controls are off by default", !ctx.computeOnClient(c -> SoundboardConfig.data.isRandomPitchControls()));
        openSoundboard(ctx);
        report.check("...so the main screen has no pitch row", ctx.computeOnClient(c -> Ui.field(soundboard(c), "pitchRange") == null));

        // Turn the feature on in the settings (Audio page) like a player.
        ctx.setScreen(() -> new SoundboardConfigScreen(null));
        ctx.waitTicks(2);
        ctx.runOnClient(c -> Ui.call(McCompat.screen(c), "switchPage", 1));
        ctx.waitTicks(2);
        ctx.runOnClient(c -> Ui.setField(Ui.field(McCompat.screen(c), "panel"), "scroll", 10_000));
        ctx.waitTicks(2);
        Toggle setting = ctx.computeOnClient(c -> {
            // The last checkbox on the Audio page is "Random pitch controls".
            Toggle last = null;
            @SuppressWarnings("unchecked")
            List<de.xcrafttm.opensoundboard.ui.Widget> children =
                    (List<de.xcrafttm.opensoundboard.ui.Widget>) Ui.field(Ui.field(McCompat.screen(c), "panel"), "children");
            for (var w : children) if (w instanceof Toggle t) last = t;
            return last;
        });
        int choicesBefore = ctx.computeOnClient(c -> countPanel(McCompat.screen(c), Choice.class));
        Ui.click(ctx, setting);
        ctx.waitTicks(2);
        report.check("The setting turns the random pitch controls on", ctx.computeOnClient(c -> SoundboardConfig.data.isRandomPitchControls()));
        int choicesAfter = ctx.computeOnClient(c -> countPanel(McCompat.screen(c), Choice.class));
        report.check("...and shows the \"Pitch mode\" choice below it", choicesAfter == choicesBefore + 1, choicesBefore + " -> " + choicesAfter);
        ctx.runOnClient(c -> Ui.setField(Ui.field(McCompat.screen(c), "panel"), "scroll", 10_000));
        ctx.waitTicks(2);
        report.screenshot("Settings - Audio with pitch controls");
        checkDescriptionsFit(ctx, report, "pitch controls on");

        ctx.runOnClient(c -> {
            SoundboardConfig.data.setRandomPitch(false);
            SoundboardConfig.data.setRandomPitchMin(SoundboardConfig.DEFAULT_RANDOM_PITCH_MIN);
            SoundboardConfig.data.setRandomPitchMax(SoundboardConfig.DEFAULT_RANDOM_PITCH_MAX);
        });
        openSoundboard(ctx);
        RangeSlider range = ctx.computeOnClient(c -> (RangeSlider) Ui.field(soundboard(c), "pitchRange"));
        report.check("The pitch range is grayed out while random pitch is off", !ctx.computeOnClient(c -> range.active));
        report.screenshot("Main screen - random pitch off");

        // Tick the checkbox like a player.
        Ui.click(ctx, ctx.computeOnClient(c -> (Toggle) Ui.field(soundboard(c), "pitchToggle")));
        report.check("Ticking the checkbox turns random pitch on", ctx.computeOnClient(c -> SoundboardConfig.data.isRandomPitch()));
        report.check("...and enables the pitch range", ctx.computeOnClient(c -> range.active));

        // Drag the left handle all the way to the left: one octave down (0.5x).
        double handleX = range.x + 1 + range.low() * (range.w - 2);
        double midY = range.y + range.h / 2.0;
        Ui.moveTo(ctx, handleX, midY);
        ctx.waitTick();
        ctx.getInput().holdMouse(Ui.leftButton());
        ctx.waitTick();
        for (int i = 1; i <= 5; i++) {
            Ui.moveTo(ctx, handleX - (handleX - range.x + 10) * i / 5.0, midY);
            ctx.waitTick();
        }
        ctx.getInput().releaseMouse(Ui.leftButton());
        ctx.waitTick();
        float lowest = ctx.computeOnClient(c -> SoundboardConfig.data.getRandomPitchMin());
        float highest = ctx.computeOnClient(c -> SoundboardConfig.data.getRandomPitchMax());
        report.check("Dragging the left handle to the end sets the lowest pitch to -12 (0.5x)", Math.abs(lowest - 0.5f) < 0.001f, lowest);
        report.check("...without moving the right handle (+3)", Math.abs(highest - SoundboardConfig.DEFAULT_RANDOM_PITCH_MAX) < 0.001f, highest);
        report.screenshot("Main screen - random pitch -12 to +3");

        // Every play stays inside the chosen range (set the "wrong" way round on purpose).
        ctx.runOnClient(c -> {
            SoundboardConfig.data.setRandomPitchMin(0.7f);
            SoundboardConfig.data.setRandomPitchMax(0.6f);
        });
        boolean inRange = true;
        StringBuilder seen = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            ctx.runOnClient(c -> SoundboardAudioSystem.play(SoundLibrary.find(LONG_SONG)));
            Ui.waitUntil(ctx, 200, c -> !loading(LONG_SONG) && playing(LONG_SONG));
            double pitch = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(LONG_SONG));
            seen.append(String.format(java.util.Locale.ROOT, "%.3f ", pitch));
            inRange &= pitch >= 0.6 - 1e-6 && pitch <= 0.7 + 1e-6;
        }
        report.check("Each play picks a pitch between the two values (even when set lowest > highest)", inRange, seen.toString().trim());

        // A sound at 1.5x really advances 1.5x as fast as real time; one at 1x advances at 1x.
        // Pitch changes only the pitch: a sound at +7 (1.5x) still plays at normal speed.
        double pitchedSpeed = playbackSpeed(ctx, 1.5f);
        double pitchNow = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(LONG_SONG));
        report.check("A sound at a higher pitch is really pitched", Math.abs(pitchNow - 1.5) < 1e-6, pitchNow);
        report.check("...but keeps its normal speed", pitchedSpeed > 0.85 && pitchedSpeed < 1.15,
                String.format(java.util.Locale.ROOT, "%.2fx", pitchedSpeed));
        openSoundboard(ctx);
        ctx.runOnClient(c -> Ui.call(soundboard(c), "select", SoundLibrary.find(LONG_SONG)));
        ctx.waitTicks(3);
        report.screenshot("Main screen shows the pitch");

        ctx.runOnClient(c -> SoundboardConfig.data.setRandomPitch(false));
        double normal = playbackSpeed(ctx, 1.0f);
        report.check("With random pitch off, sounds play at normal speed", normal > 0.85 && normal < 1.15, String.format(java.util.Locale.ROOT, "%.2fx", normal));

        // Previews stay at the normal pitch even with random pitch on.
        ctx.runOnClient(c -> {
            SoundboardAudioSystem.stopAll();
            SoundboardConfig.data.setRandomPitch(true);
            SoundboardAudioSystem.preview(SoundLibrary.find(LONG_SONG), 1f, 0f);
        });
        String preview = SoundboardAudioSystem.previewKey(LONG_SONG);
        Ui.waitUntil(ctx, 200, c -> !loading(preview) && playing(preview));
        double previewPitch = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(preview));
        report.check("Previews play at the normal pitch", previewPitch == 1.0, previewPitch);

        fixedPitch(ctx, report);

        // With the feature switched off in the settings, the checkbox no longer applies.
        ctx.runOnClient(c -> {
            SoundboardAudioSystem.stopAll();
            SoundboardConfig.data.setRandomPitchControls(false);
            SoundboardConfig.data.setRandomPitchMin(1.5f);
            SoundboardConfig.data.setRandomPitchMax(1.5f);
            SoundboardAudioSystem.play(SoundLibrary.find(LONG_SONG));
        });
        Ui.waitUntil(ctx, 200, c -> !loading(LONG_SONG) && playing(LONG_SONG));
        double offPitch = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(LONG_SONG));
        report.check("Turning the setting off plays sounds at normal pitch again", offPitch == 1.0, offPitch);

        ctx.runOnClient(c -> {
            SoundboardAudioSystem.stopAll();
            SoundboardConfig.data.setRandomPitch(false);
            SoundboardConfig.data.setRandomPitchMin(SoundboardConfig.DEFAULT_RANDOM_PITCH_MIN);
            SoundboardConfig.data.setRandomPitchMax(SoundboardConfig.DEFAULT_RANDOM_PITCH_MAX);
            SoundboardConfig.save();
        });
    }

    /** Pitch mode "per sound": one slider for the selected sound's own pitch. */
    private static void fixedPitch(ClientGameTestContext ctx, Report report) {
        ctx.runOnClient(c -> {
            SoundboardAudioSystem.stopAll();
            SoundboardConfig.data.setRandomPitchControls(true);
            SoundboardConfig.data.setPitchMode(SoundboardConfig.PITCH_PER_SOUND);
            SoundboardConfig.data.setRandomPitch(true);
        });
        openSoundboard(ctx);
        de.xcrafttm.opensoundboard.ui.widgets.Slider slider = ctx.computeOnClient(c ->
                (de.xcrafttm.opensoundboard.ui.widgets.Slider) Ui.field(soundboard(c), "pitchSlider"));
        report.check("\"Per sound\" mode shows one pitch slider instead of the range",
                slider != null && ctx.computeOnClient(c -> Ui.field(soundboard(c), "pitchRange") == null));
        report.check("...which is grayed out until a sound is selected", !ctx.computeOnClient(c -> slider.active));

        ctx.runOnClient(c -> Ui.call(soundboard(c), "select", SoundLibrary.find(LONG_SONG)));
        ctx.waitTick();
        report.check("Selecting a sound enables it", ctx.computeOnClient(c -> slider.active));

        // Click the right end: +12, one octave up.
        Ui.click(ctx, slider.x + slider.w - 1, slider.y + slider.h / 2.0);
        float saved = ctx.computeOnClient(c -> SoundboardConfig.get(LONG_SONG).getPitch());
        report.check("Clicking the right end sets the sound's pitch to +12", saved == 12f, saved);
        ctx.runOnClient(c -> SoundboardAudioSystem.play(SoundLibrary.find(LONG_SONG)));
        Ui.waitUntil(ctx, 200, c -> !loading(LONG_SONG) && playing(LONG_SONG));
        double playing = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(LONG_SONG));
        report.check("The sound plays at its own pitch (+12 = 2x)", Math.abs(playing - 2.0) < 1e-6, playing);
        report.check("...with the pitch-shifted audio in place", ctx.computeOnClient(c -> pitchedAudioPlaying(LONG_SONG)));
        ctx.waitTicks(3);
        report.screenshot("Main screen - fixed pitch +12");

        // Click the middle while it plays: back to normal, right away.
        Ui.click(ctx, slider.x + 1 + 0.5 * (slider.w - 2), slider.y + slider.h / 2.0);
        double live = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(LONG_SONG));
        report.check("Moving the slider retunes the playing sound immediately", Math.abs(live - 1.0) < 1e-6, live);
        report.check("...back to the original audio", !ctx.computeOnClient(c -> pitchedAudioPlaying(LONG_SONG)));

        // Unticking the checkbox returns a playing sound to normal at once; ticking re-applies it.
        Ui.click(ctx, slider.x + slider.w - 1, slider.y + slider.h / 2.0); // back to +12
        Toggle box = ctx.computeOnClient(c -> (Toggle) Ui.field(soundboard(c), "pitchToggle"));
        Ui.click(ctx, box);
        double unticked = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(LONG_SONG));
        report.check("Unticking the checkbox puts the playing sound back to normal pitch", unticked == 1.0, unticked);
        report.check("...and disables the pitch slider", !ctx.computeOnClient(c -> slider.active));
        report.screenshot("Main screen - pitch unticked");
        Ui.click(ctx, box);
        double ticked = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(LONG_SONG));
        report.check("Ticking it again re-applies the sound's pitch", Math.abs(ticked - 2.0) < 1e-6, ticked);
        report.check("...and the re-pitched audio is swapped in while it plays",
                Ui.waitUntil(ctx, 100, c -> pitchedAudioPlaying(LONG_SONG)));

        ctx.runOnClient(c -> SoundboardAudioSystem.play(SoundLibrary.find(APPLAUSE)));
        Ui.waitUntil(ctx, 200, c -> !loading(APPLAUSE) && playing(APPLAUSE));
        double other = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(APPLAUSE));
        report.check("Other sounds keep their own pitch (normal)", other == 1.0, other);

        ctx.runOnClient(c -> {
            SoundboardAudioSystem.stopAll();
            SoundboardConfig.get(LONG_SONG).setPitch(0f);
        });
        sameForAll(ctx, report);
    }

    /** Pitch mode "same for all": one slider, no selection needed, applies to every sound. */
    private static void sameForAll(ClientGameTestContext ctx, Report report) {
        ctx.runOnClient(c -> {
            SoundboardConfig.data.setPitchMode(SoundboardConfig.PITCH_GLOBAL);
            SoundboardConfig.data.setFixedPitch(0f);
        });
        openSoundboard(ctx);
        de.xcrafttm.opensoundboard.ui.widgets.Slider slider = ctx.computeOnClient(c ->
                (de.xcrafttm.opensoundboard.ui.widgets.Slider) Ui.field(soundboard(c), "pitchSlider"));
        report.check("\"Same for all\" mode shows one pitch slider", slider != null);
        report.check("...usable without selecting a sound", ctx.computeOnClient(c -> slider.active && Ui.field(soundboard(c), "selected") == null));

        Ui.click(ctx, slider.x + slider.w - 1, slider.y + slider.h / 2.0); // +12
        float global = ctx.computeOnClient(c -> SoundboardConfig.data.getFixedPitch());
        report.check("Clicking the right end sets the pitch for all sounds to +12", global == 12f, global);
        for (String key : List.of(APPLAUSE, AIRHORN)) {
            ctx.runOnClient(c -> SoundboardAudioSystem.play(SoundLibrary.find(key)));
            Ui.waitUntil(ctx, 200, c -> !loading(key) && playing(key));
            double p = ctx.computeOnClient(c -> SoundboardAudioSystem.getPitch(key));
            report.check(key + " plays at the shared pitch (2x)", Math.abs(p - 2.0) < 1e-6, p);
        }
        ctx.waitTicks(3);
        report.screenshot("Main screen - same pitch for all +12");

        ctx.runOnClient(c -> {
            SoundboardAudioSystem.stopAll();
            SoundboardConfig.data.setFixedPitch(0f);
            SoundboardConfig.data.setPitchMode(SoundboardConfig.PITCH_RANDOM);
        });
    }

    // ---------------------------------------------------------------- settings descriptions

    private static final String[] LANGUAGES = {"en_us", "de_de"};

    /** All four settings pages: each setting's description must fit its row, in every language. */
    private static void checkDescriptionsFit(ClientGameTestContext ctx, Report report, String where) {
        List<String> clipped = new java.util.ArrayList<>();
        for (int page = 0; page < 4; page++) {
            int p = page;
            ctx.runOnClient(c -> Ui.call(McCompat.screen(c), "switchPage", p));
            ctx.waitTicks(2);
            clipped.addAll(ctx.computeOnClient(OpenSoundboardGameTest::clippedDescriptions));
        }
        report.check("Every setting's description fits (English and German, " + where + ")", clipped.isEmpty(), clipped);
    }

    /**
     * Descriptions on the open settings page that need more lines than a row shows. Rows only
     * carry the (English) text, so it is matched back to its key to measure the other languages
     * at the same width.
     */
    private static List<String> clippedDescriptions(Minecraft c) {
        Object panel = Ui.field(McCompat.screen(c), "panel");
        java.util.Map<String, java.util.Map<String, String>> langs = new java.util.HashMap<>();
        for (String lang : LANGUAGES) langs.put(lang, loadLanguage(lang));
        java.util.Map<String, String> keyByEnglish = new java.util.HashMap<>();
        langs.get("en_us").forEach((k, v) -> { if (k.startsWith("tooltip.opensoundboard.")) keyByEnglish.put(v, k); });

        List<String> clipped = new java.util.ArrayList<>();
        @SuppressWarnings("unchecked")
        List<de.xcrafttm.opensoundboard.ui.Widget> children = (List<de.xcrafttm.opensoundboard.ui.Widget>) Ui.field(panel, "children");
        for (var w : children) {
            if (!(w instanceof de.xcrafttm.opensoundboard.ui.widgets.OptionRow row)) continue;
            String shown = (String) Ui.field(row, "description");
            if (shown == null || shown.isBlank()) continue;
            int width = de.xcrafttm.opensoundboard.ui.widgets.OptionRow.textWidth(row.w, (int) Ui.field(row, "controlWidth"));
            String key = keyByEnglish.get(shown);
            for (String lang : LANGUAGES) {
                String text = key == null ? (lang.equals("en_us") ? shown : null) : langs.get(lang).get(key);
                if (text == null) continue;
                int lines = de.xcrafttm.opensoundboard.ui.TextWrap.wrap(c.font, text, width, 0).size();
                if (lines > de.xcrafttm.opensoundboard.ui.widgets.OptionRow.MAX_DESCRIPTION_LINES) {
                    clipped.add(lang + " " + (key != null ? key : shown) + " (" + lines + " lines)");
                }
            }
        }
        return clipped;
    }

    private static java.util.Map<String, String> loadLanguage(String lang) {
        try (var in = OpenSoundboardGameTest.class.getResourceAsStream("/assets/opensoundboard/lang/" + lang + ".json")) {
            if (in == null) throw new IllegalStateException("missing " + lang);
            var reader = new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8);
            java.lang.reflect.Type type = new com.google.gson.reflect.TypeToken<java.util.Map<String, String>>() { }.getType();
            return new com.google.gson.Gson().fromJson(reader, type);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int countPanel(Object configScreen, Class<?> type) {
        @SuppressWarnings("unchecked")
        List<de.xcrafttm.opensoundboard.ui.Widget> children =
                (List<de.xcrafttm.opensoundboard.ui.Widget>) Ui.field(Ui.field(configScreen, "panel"), "children");
        int count = 0;
        for (var w : children) if (type.isInstance(w)) count++;
        return count;
    }

    /** Whether the pitched audio for {@code key} is in place (not just requested). */
    private static boolean pitchedAudioPlaying(String key) {
        Collection<?> sounds = (Collection<?>) Ui.field(SoundboardAudioSystem.class, "activeSounds");
        for (Object sound : sounds) {
            if (key.equals(Ui.field(sound, "key"))) return Ui.field(sound, "samples") != Ui.field(sound, "original");
        }
        return false;
    }

    /** Plays Long Song at a fixed pitch and measures how fast its position moves against the wall clock. */
    private static double playbackSpeed(ClientGameTestContext ctx, float pitch) {
        ctx.runOnClient(c -> {
            SoundboardAudioSystem.stopAll();
            SoundboardConfig.data.setRandomPitchMin(pitch);
            SoundboardConfig.data.setRandomPitchMax(pitch);
            SoundboardAudioSystem.playFile(SoundLibrary.find(LONG_SONG), 1f, 1f, 0f, false);
        });
        Ui.waitUntil(ctx, 200, c -> !loading(LONG_SONG) && playing(LONG_SONG));
        ctx.waitTicks(10); // let the audio output settle
        long songStart = ctx.computeOnClient(c -> SoundboardAudioSystem.getTimeMillis(LONG_SONG));
        long wallStart = System.nanoTime();
        while (System.nanoTime() - wallStart < 3_000_000_000L) ctx.waitTick();
        long songEnd = ctx.computeOnClient(c -> SoundboardAudioSystem.getTimeMillis(LONG_SONG));
        double wallMillis = (System.nanoTime() - wallStart) / 1_000_000.0;
        return (songEnd - songStart) / wallMillis;
    }

    private static void folders(ClientGameTestContext ctx, Report report) {
        openSoundboard(ctx);
        Ui.clickRow(ctx, ctx.computeOnClient(OpenSoundboardGameTest::list), 0);
        ctx.waitTicks(2);
        File folder = ctx.computeOnClient(c -> (File) Ui.field(SoundboardScreen.class, "currentFolder"));
        report.check("Clicking the Games folder opens it", folder != null && folder.getName().equals("Games"), folder);
        int rows = ctx.computeOnClient(c -> list(c).rowCount());
        report.check("Games shows the Retro folder, a divider, and its 2 sounds", rows == 4, rows);
        report.screenshot("Inside the Games folder");

        ctx.runOnClient(c -> Ui.call(soundboard(c), "openFolder", (Object) null));
        ctx.waitTicks(2);
        ctx.getInput().typeChars("intro");
        ctx.waitTick();
        Set<String> intros = Set.copyOf(resultKeys(ctx));
        report.check("Searching from the root finds both intro.mp3 files (root and Games/)",
                intros.equals(Set.of(INTRO_ROOT, INTRO_GAMES)), intros);
        report.screenshot("Search finds sounds in subfolders");

        boolean separate = ctx.computeOnClient(c -> {
            SoundboardConfig.get(INTRO_ROOT).setFavorite(true);
            boolean other = SoundboardConfig.get(INTRO_GAMES).isFavorite();
            SoundboardConfig.get(INTRO_ROOT).setFavorite(false);
            return !other;
        });
        report.check("Same-named sounds in different folders keep separate settings", separate);
    }

    private static void keybindCapture(ClientGameTestContext ctx, Report report) {
        openSoundboard(ctx);
        // Rows: Games, divider, Airhorn, Applause, Bruh, ...
        Ui.clickRow(ctx, ctx.computeOnClient(OpenSoundboardGameTest::list), 4);
        String selected = ctx.computeOnClient(c -> {
            File file = (File) Ui.field(soundboard(c), "selected");
            return file == null ? null : SoundLibrary.key(file);
        });
        report.check("Clicking a sound selects it", BRUH.equals(selected), selected);

        Ui.click(ctx, ctx.computeOnClient(c -> (Button) Ui.field(soundboard(c), "bindBtn")));
        report.check("The keybind button starts listening", binding(ctx));

        ctx.getInput().holdControl();
        ctx.waitTick();
        report.check("Pressing Ctrl alone keeps listening for the actual key", binding(ctx));
        ctx.getInput().pressKey(InputConstants.KEY_K);
        ctx.getInput().releaseControl();
        SoundboardConfig.KeyBind bind = ctx.computeOnClient(c -> SoundboardConfig.get(BRUH).getKeybind());
        report.check("Ctrl + K is saved as the keybind (by key name, with Ctrl)",
                bind != null && "key.keyboard.k".equals(bind.getKey()) && bind.isCtrl() && !bind.isShift() && !bind.isAlt(),
                bind);
        ctx.waitTicks(2);
        report.screenshot("Keybind set to Ctrl + K");

        Ui.click(ctx, ctx.computeOnClient(c -> (Button) Ui.field(soundboard(c), "bindBtn")));
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        bind = ctx.computeOnClient(c -> SoundboardConfig.get(BRUH).getKeybind());
        report.check("Escape while listening removes the keybind", bind == null, bind);
        report.check("...and the screen stays open", Ui.screen(ctx) instanceof SoundboardScreen);
    }

    private static void settings(ClientGameTestContext ctx, Report report) {
        ctx.setScreen(() -> new SoundboardConfigScreen(null));
        ctx.waitTicks(2);
        report.check("The settings screen opens", Ui.screen(ctx) instanceof SoundboardConfigScreen);
        String[] pages = {"General", "Audio", "Sound Wheel", "Appearance"};
        for (int i = 0; i < pages.length; i++) {
            int page = i;
            ctx.runOnClient(c -> Ui.call(McCompat.screen(c), "switchPage", page));
            ctx.waitTicks(2);
            report.screenshot("Settings - " + pages[i]);
        }
        checkDescriptionsFit(ctx, report, "large window"); // ends on the Appearance page

        // The accent color field sits inside a scrolling panel: typing must reach it too.
        TextField hex = ctx.computeOnClient(c -> (TextField) Ui.field(McCompat.screen(c), "hexField"));
        Ui.click(ctx, hex);
        Boolean textInput = Ui.textInputEnabled(ctx);
        if (textInput != null) report.check("OS text input is on for a text field inside a scrolling panel", textInput);
        ctx.getInput().pressKey(InputConstants.KEY_END);
        for (int i = 0; i < 7; i++) ctx.getInput().pressKey(InputConstants.KEY_BACKSPACE);
        ctx.getInput().typeChars("#3366CC");
        ctx.waitTicks(2);
        String accent = ctx.computeOnClient(c -> SoundboardConfig.data.getAccentColor());
        report.check("Typing a hex color changes the accent color", "#3366CC".equals(accent), accent);
        report.screenshot("Settings - custom accent color");
        ctx.runOnClient(c -> {
            SoundboardConfig.data.resetAppearance();
            SoundboardConfig.save();
            Ui.call(McCompat.screen(c), "switchPage", 0);
        });
    }

    private static void downloader(ClientGameTestContext ctx, Report report) throws Exception {
        ctx.setScreen(() -> new DownloaderScreen(null));
        ctx.waitTicks(2);
        report.check("The downloader opens", Ui.screen(ctx) instanceof DownloaderScreen);
        Ui.click(ctx, Ui.widget(ctx, TextField.class, f -> true));
        ctx.getInput().typeChars("https://example.com/video");
        ctx.waitTick();
        String text = ctx.computeOnClient(c -> ((TextField) Ui.field(McCompat.screen(c), "input")).getText());
        report.check("Typing a link into the downloader works", "https://example.com/video".equals(text), text);
        report.screenshot("Downloader - link mode");

        Ui.click(ctx, Ui.widget(ctx, Choice.class, w -> true));
        ctx.waitTicks(2);
        report.screenshot("Downloader - search mode");
        thumbnails(ctx, report);
        Ui.click(ctx, Ui.widget(ctx, Choice.class, w -> true)); // back to link mode for the next run
        ctx.waitTick();
    }

    /**
     * Search result thumbnails, with images from a local web server instead of YouTube. Expects the
     * downloader in search mode.
     */
    private static void thumbnails(ClientGameTestContext ctx, Report report) throws Exception {
        java.util.Map<String, Object> cache = thumbnailCache();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] png = solidImage(exchange.getRequestURI().getPath().contains("magenta") ? 0xFF00FF : 0x00FF00);
            exchange.sendResponseHeaders(200, png.length);
            try (exchange) {
                exchange.getResponseBody().write(png);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
            // Load both before the rows are drawn, so drawing them never asks YouTube.
            loadThumbnail(ctx, "test-magenta", base + "magenta.png");
            loadThumbnail(ctx, "test-green", base + "green.png");
            boolean loaded = Ui.waitUntil(ctx, 100, c -> thumbnailReady("test-magenta") && thumbnailReady("test-green"));
            report.check("Thumbnails load", loaded);
            if (!loaded) return;
            Object first = cache.get("test-magenta");

            showSearchResults(ctx, List.of(
                    new YtDlpManager.SearchResult("test-magenta", "Magenta thumbnail", "Test channel", 65, 1234),
                    new YtDlpManager.SearchResult("test-green", "Green thumbnail", "Test channel", 5, 1_500_000)));
            BufferedImage shot = ImageIO.read(report.screenshot("Downloader - search results").toFile());
            int magenta = countPixels(shot, 0xFF00FF);
            int green = countPixels(shot, 0x00FF00);
            report.check("Thumbnails are drawn in the search results", magenta > 3000 && green > 3000,
                    magenta + " magenta and " + green + " green pixels");

            showSearchResults(ctx, List.of());
            for (int i = 0; i < 80; i++) loadThumbnail(ctx, "test-fill-" + i, base + "green.png");
            boolean evicted = Ui.waitUntil(ctx, 200, c -> thumbnailReady("test-fill-79") && !cache.containsKey("test-magenta")
                    && !cache.containsKey("test-green"));
            report.check("Old thumbnails leave the full cache", evicted, cache.size() + " cached");
            report.check("Removed thumbnails free their texture", ctx.computeOnClient(c -> textureClosed(Ui.field(first, "texture"))));
            ctx.waitTicks(2);
        } finally {
            showSearchResults(ctx, List.of());
            server.stop(0);
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, Object> thumbnailCache() {
        return (java.util.Map<String, Object>) Ui.field(Thumbnails.class, "CACHE");
    }

    private static void loadThumbnail(ClientGameTestContext ctx, String key, String url) {
        ctx.runOnClient(c -> {
            try {
                var constructor = Class.forName(Thumbnails.class.getName() + "$Entry").getDeclaredConstructor();
                constructor.setAccessible(true);
                Object entry = constructor.newInstance();
                thumbnailCache().put(key, entry);
                Ui.call(Thumbnails.class, "load", key, url, entry);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static boolean thumbnailReady(String key) {
        Object entry = thumbnailCache().get(key);
        return entry != null && "READY".equals(String.valueOf(Ui.field(entry, "status")));
    }

    /** Whether the GPU texture behind a thumbnail is gone (older versions also forget about it). */
    private static boolean textureClosed(Object texture) {
        Object gpuTexture = Ui.field(texture, "texture");
        return gpuTexture == null || Boolean.TRUE.equals(Ui.call(gpuTexture, "isClosed"));
    }

    private static void showSearchResults(ClientGameTestContext ctx, List<YtDlpManager.SearchResult> results) {
        ctx.runOnClient(c -> {
            Class<?> manager = YouTubeSearchManager.class;
            Ui.setField(manager, "results", results);
            Ui.setField(manager, "state", results.isEmpty() ? YouTubeSearchManager.State.IDLE : YouTubeSearchManager.State.DONE);
            Ui.setField(manager, "revision", YouTubeSearchManager.snapshot().revision() + 1);
        });
        ctx.waitTicks(3);
    }

    private static byte[] solidImage(int rgb) throws IOException {
        BufferedImage image = new BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) image.setRGB(x, y, rgb);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static int countPixels(BufferedImage image, int rgb) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xFFFFFF) == rgb) count++;
            }
        }
        return count;
    }

    private static void wheelEditor(ClientGameTestContext ctx, Report report) {
        ctx.runOnClient(c -> {
            SoundboardConfig.data.setWheelCustomLayout(true);
            WheelLayoutConfig.set(0, null);
        });
        ctx.setScreen(() -> new WheelLayoutEditorScreen(null));
        ctx.waitTicks(2);
        report.screenshot("Wheel editor");

        moveToSlice(ctx, 0);
        ctx.waitTick();
        ctx.getInput().pressMouse(Ui.leftButton());
        ctx.waitTicks(2);
        report.check("Clicking a slot opens the song picker", Ui.screen(ctx) instanceof SongPickerScreen);
        report.screenshot("Song picker");

        // Picker rows are sorted by name: Airhorn, Applause, Bruh, intro, intro, Level Up, Long Song, ...
        int longSong = 6;
        ScrollList pickerList = ctx.computeOnClient(c -> (ScrollList) Ui.field(McCompat.screen(c), "list"));
        Ui.clickRow(ctx, pickerList, longSong, 8); // the play button at the left edge
        boolean previewing = Ui.waitUntil(ctx, 200, c -> playing(SoundboardAudioSystem.previewKey(LONG_SONG)) && !loading(SoundboardAudioSystem.previewKey(LONG_SONG)));
        report.check("The play button previews the sound", previewing);
        report.check("The preview is separate from real playback (only you hear it)", !ctx.computeOnClient(c -> playing(LONG_SONG)));

        Ui.clickRow(ctx, pickerList, longSong);
        ctx.waitTicks(2);
        String slot = ctx.computeOnClient(c -> WheelLayoutConfig.get(0));
        report.check("Picking a sound assigns it to the slot (by its path)", LONG_SONG.equals(slot), slot);
        report.check("Picking stops the preview", !ctx.computeOnClient(c -> playing(SoundboardAudioSystem.previewKey(LONG_SONG))));
        report.check("...and returns to the editor", Ui.screen(ctx) instanceof WheelLayoutEditorScreen);
        report.screenshot("Wheel editor with a slot assigned");

        ctx.runOnClient(c -> {
            WheelLayoutConfig.set(0, null);
            WheelLayoutConfig.save();
            SoundboardConfig.data.setWheelCustomLayout(false);
            SoundboardConfig.save();
        });
    }

    private static void vanillaStyle(ClientGameTestContext ctx, Report report) {
        ctx.runOnClient(c -> SoundboardConfig.data.setVanillaComponents(true));
        openSoundboard(ctx);
        report.screenshot("Soundboard (vanilla style)");

        Ui.click(ctx, ctx.computeOnClient(OpenSoundboardGameTest::searchField));
        ctx.getInput().typeChars("app");
        ctx.waitTick();
        List<String> results = resultKeys(ctx);
        report.check("Search works in the vanilla style", results.equals(List.of(APPLAUSE)), results);
        report.screenshot("Vanilla style search");

        ctx.setScreen(() -> new SoundboardConfigScreen(null));
        ctx.waitTicks(2);
        report.screenshot("Settings (vanilla style)");
        ctx.setScreen(() -> new DownloaderScreen(null));
        ctx.waitTicks(2);
        report.screenshot("Downloader (vanilla style)");

        ctx.runOnClient(c -> {
            SoundboardConfig.data.setVanillaComponents(false);
            SoundboardConfig.save();
        });
    }

    private static void inWorld(ClientGameTestContext ctx, Report report) {
        try (TestSingleplayerContext world = ctx.worldBuilder().create()) {
            waitForWorld(ctx, world);
            report.screenshot("In a world");

            // A per-sound keybind plays its sound (keybinds are polled every tick).
            ctx.runOnClient(c -> {
                SoundboardAudioSystem.stopAll();
                SoundboardConfig.get(LONG_SONG).setKeybind(Keys.keyBind(InputConstants.KEY_K, 0, 0));
                SoundboardConfig.get(BRUH).setKeybind(Keys.keyBind(InputConstants.KEY_K, 0, Keys.MOD_CONTROL));
            });
            ctx.getInput().holdKeyFor(InputConstants.KEY_K, 3);
            report.check("Pressing K plays the sound bound to K",
                    Ui.waitUntil(ctx, 200, c -> playing(LONG_SONG) && !loading(LONG_SONG)));
            report.check("...but not the one bound to Ctrl + K", !ctx.computeOnClient(c -> playing(BRUH)));
            ctx.waitTicks(5); // the key has to be seen released before the next press counts
            ctx.getInput().holdKeyFor(InputConstants.KEY_K, 3);
            report.check("Pressing K again stops it (\"play / stop\" mode)", Ui.waitUntil(ctx, 20, c -> !playing(LONG_SONG)));
            ctx.runOnClient(c -> {
                SoundboardConfig.get(LONG_SONG).setKeybind(null);
                SoundboardConfig.get(BRUH).setKeybind(null);
                SoundboardAudioSystem.stopAll();
            });

            // The sound wheel: hold its key, point at a sound, release to play it.
            ctx.runOnClient(c -> {
                KeyMapping wheelKey = OpenSoundboardClient.wheelKeyMapping();
                wheelKey.setKey(Keys.keyboardType().getOrCreate(InputConstants.KEY_G));
                KeyMapping.resetMapping();
            });
            ctx.getInput().holdKey(InputConstants.KEY_G);
            boolean opened = Ui.waitUntil(ctx, 40, c -> McCompat.screen(c) instanceof SoundWheelOverlay);
            report.check("Holding the wheel key opens the sound wheel", opened);
            if (opened) {
                int slot = ctx.computeOnClient(c -> {
                    @SuppressWarnings("unchecked")
                    List<File> slots = (List<File>) Ui.field(McCompat.screen(c), "slots");
                    for (int i = 0; i < slots.size(); i++) {
                        if (slots.get(i) != null && slots.get(i).getName().equals("Long Song.mp3")) return i;
                    }
                    return -1;
                });
                report.check("Long Song is on the first wheel page", slot >= 0, slot);
                moveToSlice(ctx, slot);
                ctx.waitTicks(2);
                int hovered = ctx.computeOnClient(c -> (int) Ui.field(McCompat.screen(c), "hovered"));
                report.check("Pointing at a slice highlights it", hovered == slot, hovered);
                report.screenshot("Sound wheel");
            }
            ctx.getInput().releaseKey(InputConstants.KEY_G);
            report.check("Releasing the key closes the wheel", Ui.waitUntil(ctx, 20, c -> McCompat.screen(c) == null));
            report.check("...and plays the pointed-at sound", Ui.waitUntil(ctx, 200, c -> playing(LONG_SONG)));

            openSoundboard(ctx);
            ctx.waitTicks(10);
            report.screenshot("Soundboard in a world (while playing)");
            ctx.runOnClient(c -> SoundboardAudioSystem.stopAll());
            ctx.setScreen(() -> null);
            // Leave only once the server is running normally (not paused), see pauseOnLostFocus above.
            Ui.waitUntil(ctx, 40, c -> c.getSingleplayerServer() == null || !c.getSingleplayerServer().isPaused());
            ctx.waitTicks(2);
            // Fabric's test framework occasionally deadlocks its own threads while leaving a world
            // (client waits for the server to stop, server waits for the next test tick). Save the
            // results first; testAllVersions recognises the marker and reports the hang separately.
            report.info(LEAVING_WORLD_MARKER);
            report.write();
        }
    }

    /** Last report line before leaving the world; see testAllVersions in stonecutter.gradle.kts. */
    static final String LEAVING_WORLD_MARKER = "All checks done; leaving the test world.";

    /** Minecraft's default window (854x480, automatic GUI scale): records how much of the list fits. */
    private static void smallWindow(ClientGameTestContext ctx, Report report) {
        Ui.setWindow(ctx, 854, 480, 0);

        // Narrowest settings rows: every description (with the pitch rows shown) still fits.
        ctx.runOnClient(c -> {
            SoundboardConfig.data.setVanillaComponents(false);
            SoundboardConfig.data.setRandomPitchControls(true);
        });
        ctx.setScreen(() -> new SoundboardConfigScreen(null));
        ctx.waitTicks(2);
        checkDescriptionsFit(ctx, report, "small window");
        ctx.runOnClient(c -> Ui.call(McCompat.screen(c), "switchPage", 1));
        ctx.waitTicks(2);
        ctx.runOnClient(c -> Ui.setField(Ui.field(McCompat.screen(c), "panel"), "scroll", 10_000));
        ctx.waitTicks(2);
        report.screenshot("Small window - settings Audio");
        ctx.runOnClient(c -> SoundboardConfig.data.setRandomPitchControls(false));

        for (boolean vanilla : new boolean[]{false, true}) {
            ctx.runOnClient(c -> SoundboardConfig.data.setVanillaComponents(vanilla));
            openSoundboard(ctx);
            String style = vanilla ? "vanilla" : "modern";
            double rows = ctx.computeOnClient(c -> {
                ScrollList list = list(c);
                @SuppressWarnings("unchecked")
                List<ScrollList.Row> all = (List<ScrollList.Row>) Ui.field(list, "rows");
                return list.h / (double) (all.get(all.size() - 1).height() + (int) Ui.field(list, "rowGap"));
            });
            report.info(String.format("Default window, %s style: the sound list fits %.1f rows", style, rows));
            report.screenshot("Small window - " + style + " style");
        }
        ctx.runOnClient(c -> {
            SoundboardConfig.data.setVanillaComponents(false);
            SoundboardConfig.save();
        });
    }

    // ---------------------------------------------------------------- helpers

    private static void openSoundboard(ClientGameTestContext ctx) {
        ctx.runOnClient(c -> {
            Ui.setField(SoundboardScreen.class, "currentFolder", null);
            SoundboardConfig.saveLastOpenedFolder(null);
        });
        ctx.setScreen(SoundboardScreen::new);
        ctx.waitTicks(3);
    }

    private static SoundboardScreen soundboard(Minecraft c) {
        return (SoundboardScreen) McCompat.screen(c);
    }

    private static TextField searchField(Minecraft c) {
        return (TextField) Ui.field(soundboard(c), "search");
    }

    private static ScrollList list(Minecraft c) {
        return (ScrollList) Ui.field(soundboard(c), "list");
    }

    private static boolean binding(ClientGameTestContext ctx) {
        return ctx.computeOnClient(c -> (boolean) Ui.field(soundboard(c), "binding"));
    }

    @SuppressWarnings("unchecked")
    private static List<String> resultKeys(ClientGameTestContext ctx) {
        return ctx.computeOnClient(c -> ((List<File>) Ui.field(soundboard(c), "results")).stream()
                .map(SoundLibrary::key)
                .collect(Collectors.toList()));
    }

    private static boolean playing(String key) {
        return SoundboardAudioSystem.isPlaying(key);
    }

    private static boolean loading(String key) {
        return SoundboardAudioSystem.isLoading(key);
    }

    /** How many copies of {@code key} are in the mixer right now. */
    private static int activeCopies(String key) {
        Collection<?> sounds = (Collection<?>) Ui.field(SoundboardAudioSystem.class, "activeSounds");
        int count = 0;
        for (Object sound : sounds) {
            if (key.equals(Ui.field(sound, "key"))) count++;
        }
        return count;
    }

    /** Point the mouse at the middle of slice {@code index} of the pie wheel on screen. */
    private static void moveToSlice(ClientGameTestContext ctx, int index) {
        double[] point = ctx.computeOnClient(c -> {
            Object wheel = Ui.field(McCompat.screen(c), "wheel");
            int cx = (int) Ui.field(wheel, "cx");
            int cy = (int) Ui.field(wheel, "cy");
            int inner = (int) Ui.field(wheel, "inner");
            int outer = (int) Ui.field(wheel, "outer");
            int count = (int) Ui.field(wheel, "count");
            double angle = -Math.PI / 2 + index * (2 * Math.PI / count); // slice 0 is at the top
            double radius = (inner + outer) / 2.0;
            return new double[]{cx + Math.cos(angle) * radius, cy + Math.sin(angle) * radius};
        });
        Ui.moveTo(ctx, point[0], point[1]);
    }

    /**
     * Wait until the world is loaded and drawn. The helper for this moved between Fabric API
     * versions (getClientWorld() on 1.21.11, getConnection() on 26.x), so it is looked up.
     */
    private static void waitForWorld(ClientGameTestContext ctx, TestSingleplayerContext world) {
        Object holder = Ui.callIfPresent(world, "getConnection");
        if (holder == null) holder = Ui.callIfPresent(world, "getClientWorld");
        if (holder != null) {
            try {
                Method wait = holder.getClass().getMethod("waitForChunksRender");
                wait.setAccessible(true);
                wait.invoke(holder);
                return;
            } catch (ReflectiveOperationException ignored) {
            }
        }
        ctx.waitTicks(100);
    }
}

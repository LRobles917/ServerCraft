package io.github.lrobles917.servercraft.ui;

import java.util.Objects;

import io.github.lrobles917.servercraft.core.BackgroundTaskRunner;
import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.theme.Theme;
import io.github.lrobles917.servercraft.theme.ThemePreferenceService;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.ListChangeListener;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.shape.SVGPath;
import javafx.stage.Window;

/**
 * Applies the light or dark theme to every window the launcher opens (the main window
 * and its dialogs) and makes the header buttons that switch it: a moon while the
 * window is light (click for dark), a sun while it is dark (click for light). The
 * choice is remembered by {@link ThemePreferenceService}.
 */
public final class ThemeSwitcher {

    /**
     * The style class the stylesheet's dark colours hang off, set on each scene's root.
     */
    public static final String DARK_STYLE_CLASS = "dark";

    /** A crescent moon, 24 × 24. */
    private static final String MOON_PATH = "M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79z";
    /** The sun's disc, 24 × 24. */
    private static final String SUN_DISC_PATH = "M12 7a5 5 0 1 0 0 10a5 5 0 1 0 0-10z";
    /** The sun's eight rays, drawn as strokes. */
    private static final String SUN_RAYS_PATH = "M12 1v2M12 21v2M4.22 4.22l1.42 1.42M18.36 18.36l1.42 1.42"
            + "M1 12h2M21 12h2M4.22 19.78l1.42-1.42M18.36 5.64l1.42-1.42";

    private final String stylesheetUrl;
    private final ThemePreferenceService preferenceService;
    private final BackgroundTaskRunner backgroundTaskRunner;
    private final ErrorReporter errorReporter;
    private final ObjectProperty<Theme> currentTheme;

    /**
     * @param stylesheetUrl        the launcher's stylesheet, added to every window
     * @param preferenceService    where the choice is remembered
     * @param backgroundTaskRunner saves the choice off the UI thread
     * @param errorReporter        where a failed save is reported
     */
    public ThemeSwitcher(
            final String stylesheetUrl,
            final ThemePreferenceService preferenceService,
            final BackgroundTaskRunner backgroundTaskRunner,
            final ErrorReporter errorReporter) {
        this.stylesheetUrl = Objects.requireNonNull(stylesheetUrl, "stylesheetUrl");
        this.preferenceService = Objects.requireNonNull(preferenceService, "preferenceService");
        this.backgroundTaskRunner = Objects.requireNonNull(backgroundTaskRunner, "backgroundTaskRunner");
        this.errorReporter = Objects.requireNonNull(errorReporter, "errorReporter");
        this.currentTheme = new SimpleObjectProperty<>(preferenceService.readTheme());
    }

    /**
     * Styles every window that is open now or opens later (dialogs included), and
     * restyles them all when the theme changes. Call once, on the UI thread.
     */
    public void applyToAllWindows() {
        Window.getWindows().forEach(this::styleWindow);
        Window.getWindows().addListener((ListChangeListener<Window>) windowChange -> {
            while (windowChange.next()) {
                windowChange.getAddedSubList().forEach(this::styleWindow);
            }
        });
        currentTheme.addListener((observable, previousTheme, newTheme) ->
                Window.getWindows().stream()
                        .map(Window::getScene)
                        .filter(Objects::nonNull)
                        .forEach(openScene -> styleRoot(openScene.getRoot())));
    }

    /**
     * @return a new header button showing a moon (light theme) or a sun (dark theme);
     *         each screen gets its own, and all of them follow the current theme
     */
    public Button createToggleButton() {
        final Button toggleButton = new Button();
        toggleButton.getStyleClass().add("theme-toggle");
        toggleButton.setFocusTraversable(false);
        toggleButton.setOnAction(ignoredEvent -> switchTheme());
        showThemeOnButton(toggleButton, currentTheme.get());
        currentTheme.addListener((observable, previousTheme, newTheme) ->
                showThemeOnButton(toggleButton, newTheme));
        return toggleButton;
    }

    private void switchTheme() {
        final Theme chosenTheme = currentTheme.get().getOppositeTheme();
        currentTheme.set(chosenTheme);
        backgroundTaskRunner.runInBackground(
                () -> preferenceService.writeTheme(chosenTheme),
                saveResult -> {
                    if (saveResult.isFailure()) {
                        errorReporter.reportError(saveResult.getError());
                    }
                });
    }

    private void showThemeOnButton(final Button toggleButton, final Theme theme) {
        final boolean isLight = theme == Theme.LIGHT;
        toggleButton.setGraphic(isLight ? createMoonIcon() : createSunIcon());
        toggleButton.setTooltip(new Tooltip(isLight ? "Switch to dark mode" : "Switch to light mode"));
        toggleButton.setAccessibleText(isLight ? "Switch to dark mode" : "Switch to light mode");
    }

    private static Node createMoonIcon() {
        final SVGPath moonShape = new SVGPath();
        moonShape.setContent(MOON_PATH);
        moonShape.getStyleClass().add("theme-moon");
        return scaleIcon(new Group(moonShape));
    }

    private static Node createSunIcon() {
        final SVGPath discShape = new SVGPath();
        discShape.setContent(SUN_DISC_PATH);
        discShape.getStyleClass().add("theme-sun");
        final SVGPath raysShape = new SVGPath();
        raysShape.setContent(SUN_RAYS_PATH);
        raysShape.getStyleClass().add("theme-sun-rays");
        return scaleIcon(new Group(discShape, raysShape));
    }

    private static Node scaleIcon(final Group iconGroup) {
        iconGroup.setScaleX(0.75);
        iconGroup.setScaleY(0.75);
        return new Group(iconGroup);
    }

    private void styleWindow(final Window window) {
        attachToScene(window.getScene());
        window.sceneProperty().addListener((observable, previousScene, newScene) -> attachToScene(newScene));
    }

    /**
     * Adds the stylesheet and the theme class to a scene, and follows its root if it is
     * replaced. Called once per scene.
     */
    private void attachToScene(final Scene scene) {
        if (scene == null) {
            return;
        }
        if (!scene.getStylesheets().contains(stylesheetUrl)) {
            scene.getStylesheets().add(stylesheetUrl);
        }
        styleRoot(scene.getRoot());
        scene.rootProperty().addListener((observable, previousRoot, newRoot) -> styleRoot(newRoot));
    }

    private void styleRoot(final Parent root) {
        if (root == null) {
            return;
        }
        root.getStyleClass().remove(DARK_STYLE_CLASS);
        if (currentTheme.get() == Theme.DARK) {
            root.getStyleClass().add(DARK_STYLE_CLASS);
        }
    }
}

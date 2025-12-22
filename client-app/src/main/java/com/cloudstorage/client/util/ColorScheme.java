package com.cloudstorage.client.util;

import javafx.scene.paint.Color;

/**
 * Color scheme constants for the application UI.
 * Provides named color constants instead of hardcoded hex values.
 */
public class ColorScheme {
    
    // Background colors
    /** Light cream/pink background color */
    public static final String BACKGROUND_LIGHT = "#FFF2F2";
    public static final Color BACKGROUND_LIGHT_COLOR = Color.rgb(255, 242, 242);
    
    // Primary colors
    /** Light blue - used for borders, secondary elements */
    public static final String PRIMARY_LIGHT = "#A9B5DF";
    public static final Color PRIMARY_LIGHT_COLOR = Color.rgb(169, 181, 223);
    
    /** Medium blue - used for buttons, primary actions */
    public static final String PRIMARY_MEDIUM = "#7886C7";
    public static final Color PRIMARY_MEDIUM_COLOR = Color.rgb(120, 134, 199);
    
    /** Dark blue - used for text, headers, emphasis */
    public static final String PRIMARY_DARK = "#2D336B";
    public static final Color PRIMARY_DARK_COLOR = Color.rgb(45, 51, 107);
    
    // Derived styles
    /** Background style for main containers */
    public static final String STYLE_BACKGROUND = "-fx-background-color: " + BACKGROUND_LIGHT + ";";
    
    /** Border style using light blue */
    public static final String STYLE_BORDER = "-fx-border-color: " + PRIMARY_LIGHT + "; -fx-border-width: 1px;";
    
    /** Text style for headers and titles */
    public static final String STYLE_TEXT_HEADER = "-fx-text-fill: " + PRIMARY_DARK + "; -fx-font-weight: bold;";
    
    /** Text style for regular text */
    public static final String STYLE_TEXT_REGULAR = "-fx-text-fill: " + PRIMARY_DARK + ";";
    
    /** Button style for primary actions */
    public static final String STYLE_BUTTON_PRIMARY = "-fx-background-color: " + PRIMARY_MEDIUM + "; -fx-text-fill: white; -fx-font-weight: bold;";
    
    /** Button style for secondary actions */
    public static final String STYLE_BUTTON_SECONDARY = "-fx-background-color: " + PRIMARY_LIGHT + "; -fx-text-fill: " + PRIMARY_DARK + "; -fx-font-weight: bold;";
    
    /** Input field style */
    public static final String STYLE_INPUT = "-fx-background-color: white; -fx-border-color: " + PRIMARY_LIGHT + "; -fx-border-width: 1px;";
    
    /** Error text style */
    public static final String STYLE_ERROR = "-fx-text-fill: red;";
    
    /** Success text style */
    public static final String STYLE_SUCCESS = "-fx-text-fill: green;";
    
    /** Warning text style */
    public static final String STYLE_WARNING = "-fx-text-fill: orange;";
    
    // Additional UI component styles
    /** Menu bar style */
    public static final String STYLE_MENU_BAR = "-fx-background-color: " + PRIMARY_LIGHT + "; " + STYLE_BORDER + " -fx-border-width: 0 0 1 0;";
    
    /** Toolbar style */
    public static final String STYLE_TOOLBAR = "-fx-background-color: " + BACKGROUND_LIGHT + "; " + STYLE_BORDER + " -fx-border-width: 0 0 1 0;";
    
    /** Button style for toolbar buttons */
    public static final String STYLE_BUTTON_TOOLBAR = "-fx-background-color: white; -fx-border-color: " + PRIMARY_LIGHT + ";";
    
    /** Panel background style (white) */
    public static final String STYLE_PANEL_WHITE = "-fx-background-color: white;";
    
    /** Panel with border style */
    public static final String STYLE_PANEL_BORDERED = STYLE_PANEL_WHITE + " " + STYLE_BORDER + " -fx-border-width: 0 1 0 0;";
    
    /** Status bar style */
    public static final String STYLE_STATUS_BAR = "-fx-background-color: " + PRIMARY_LIGHT + "; " + STYLE_BORDER + " -fx-border-width: 1 0 0 0;";
    
    /** Text style for secondary/muted text */
    public static final String STYLE_TEXT_MUTED = "-fx-text-fill: " + PRIMARY_DARK + "; opacity: 0.7;";
    
    /** Label style for headers */
    public static final String STYLE_LABEL_HEADER = "-fx-font-weight: bold; -fx-padding: 5; " + STYLE_TEXT_HEADER;
    
    /** Button style for danger actions (delete, etc.) */
    public static final String STYLE_BUTTON_DANGER = "-fx-background-color: #ff4444; -fx-text-fill: white;";
    
    /** Button style for info actions */
    public static final String STYLE_BUTTON_INFO = "-fx-background-color: #2196F3; -fx-text-fill: white;";
    
    /** Search panel style */
    public static final String STYLE_SEARCH_PANEL = "-fx-background-color: " + BACKGROUND_LIGHT + "; " + STYLE_BORDER + " -fx-border-width: 0 0 1 0;";
    
    // Private constructor to prevent instantiation
    private ColorScheme() {
        throw new UnsupportedOperationException("ColorScheme is a utility class and cannot be instantiated");
    }
}

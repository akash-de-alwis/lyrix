package com.aura.music.ui.theme

/**
 * The LYRIX logo's two pieces, traced from the owner's design (design/app-icon.png, overlay check in
 * design/aura-logo-overlay.png). Both live in a 100 x 100 box. Piece A = the left tall block joined to
 * the top bar; piece B = piece A turned 180 degrees (right block + bottom bar). The same shapes are in
 * res/drawable/aura_logo.xml, design/aura-logo.svg and every launcher/splash/notification drawable.
 */
object AuraLogoPaths {
    const val VIEWPORT = 100f

    const val PIECE_A = "M0,33.036A10.093,10.093,0,0,1,10.093,22.943L21.382,22.943A10.539,10.539,0,0,0,31.921,12.404L31.921,9.992A9.992,9.992,0,0,1,41.913,0L60.64,0A9.992,9.992,0,0,1,70.632,9.992L70.632,10.397A9.992,9.992,0,0,1,60.64,20.389L39.765,20.389A10.458,10.458,0,0,0,29.307,30.847L29.307,66.923A10.093,10.093,0,0,1,19.214,77.017L10.093,77.017A10.093,10.093,0,0,1,0,66.923Z"

    const val PIECE_B = "M100,66.923A10.093,10.093,0,0,1,89.907,77.017L78.618,77.017A10.539,10.539,0,0,0,68.079,87.556L68.079,89.968A9.992,9.992,0,0,1,58.087,99.959L39.36,99.959A9.992,9.992,0,0,1,29.368,89.968L29.368,89.562A9.992,9.992,0,0,1,39.36,79.57L60.235,79.57A10.458,10.458,0,0,0,70.693,69.112L70.693,33.036A10.093,10.093,0,0,1,80.786,22.943L89.907,22.943A10.093,10.093,0,0,1,100,33.036Z"

    /** How wide the logo is inside a 108-unit splash/foreground drawable at its original size (your PNG). */
    const val IN_108_ORIGINAL = 50.75f
}

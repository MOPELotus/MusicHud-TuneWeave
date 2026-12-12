package indi.mopelotus.musichud.client.ui.hud.layout;

public sealed interface LayoutSpec permits BoxSpec, LeafSpec {
    BoxStyleSpec style();
}

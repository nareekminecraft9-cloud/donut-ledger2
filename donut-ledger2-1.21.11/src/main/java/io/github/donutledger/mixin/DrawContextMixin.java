package io.github.donutledger.mixin;

import io.github.donutledger.OrderScreenHook;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DrawContext.class)
public abstract class DrawContextMixin {

    @Inject(method = "drawText(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;IIIZ)V", at = @At("HEAD"))
    private void donutledger$captureText(
        TextRenderer textRenderer,
        Text text,
        int x,
        int y,
        int color,
        boolean shadow,
        CallbackInfo cir
    ) {
        if (text != null) {
            OrderScreenHook.recordRenderedText(text.getString());
        }
    }

    @Inject(method = "drawText(Lnet/minecraft/client/font/TextRenderer;Ljava/lang/String;IIIZ)V", at = @At("HEAD"))
    private void donutledger$captureString(
        TextRenderer textRenderer,
        String text,
        int x,
        int y,
        int color,
        boolean shadow,
        CallbackInfo cir
    ) {
        if (text != null) {
            OrderScreenHook.recordRenderedText(text);
        }
    }

    @Inject(method = "drawText(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/OrderedText;IIIZ)V", at = @At("HEAD"))
    private void donutledger$captureOrderedText(
        TextRenderer textRenderer,
        OrderedText text,
        int x,
        int y,
        int color,
        boolean shadow,
        CallbackInfo cir
    ) {
        if (text == null) return;
        StringBuilder sb = new StringBuilder();
        text.accept((index, style, codePoint) -> {
            sb.appendCodePoint(codePoint);
            return true;
        });
        if (sb.length() > 0) {
            OrderScreenHook.recordRenderedText(sb.toString());
        }
    }
}

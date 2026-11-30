package com.marketing.businessapi.imagetools;

public final class ImageToolsModels {
    private ImageToolsModels() {}

    /** The workbench uploads one downscaled photo of its own, base64-encoded without the data-url prefix;
     *  the tool pages work on local files, so unlike generation there is no product or asset id here.
     *  The image model identifies and erases the overlays itself — there is no mark list to confirm. */
    public record EraseRequest(String image, String mimeType) {}

    /** The image model's edited photo, as base64 JPEG with its pixel size. */
    public record Erased(String jpeg, String model, int width, int height) {}
}

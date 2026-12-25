export const MAX_IMAGE_ICON_CHARS = 15_500;

export interface EncodedImageIcon {
  encodedData: string;
  label: string;
}

const TARGET_SIZES = [96, 80, 64, 48] as const;
const TARGET_QUALITIES = [0.82, 0.68, 0.52, 0.38] as const;
const JPEG_FALLBACK_BG = "#FFFDF7";

function deriveFriendlyLabel(rawName: string): string {
  const withoutExtension = rawName.trim().replace(/\.[^./\\]+$/, "");
  const withoutCameraPrefix = withoutExtension.replace(
    /^(?:IMG|PXL|DSC|MVIMG|Screenshot)[_-]+/i,
    ""
  );
  const cleaned = withoutCameraPrefix
    .replace(/[_-]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  if (cleaned.length === 0 || /^\d{6,}$/.test(cleaned.replace(/\s+/g, ""))) {
    return "Custom Photo";
  }
  return cleaned.slice(0, 30).trim();
}

function toPrefixedIconData(dataUrl: string): string | null {
  if (dataUrl.startsWith("data:image/webp;base64,")) {
    return `img_webp:${dataUrl.slice("data:image/webp;base64,".length)}`;
  }
  if (dataUrl.startsWith("data:image/jpeg;base64,")) {
    return `img_jpeg:${dataUrl.slice("data:image/jpeg;base64,".length)}`;
  }
  if (dataUrl.startsWith("data:image/png;base64,")) {
    return `img_png:${dataUrl.slice("data:image/png;base64,".length)}`;
  }
  return null;
}

function drawScaledCopy(
  source: HTMLCanvasElement,
  size: number,
  fillBackground?: string
): HTMLCanvasElement | null {
  if (typeof document === "undefined") return null;
  const target = document.createElement("canvas");
  target.width = size;
  target.height = size;
  const ctx = target.getContext("2d");
  if (!ctx) return null;
  if (fillBackground) {
    ctx.fillStyle = fillBackground;
    ctx.fillRect(0, 0, size, size);
  }
  ctx.drawImage(source, 0, 0, size, size);
  return target;
}

function tryEncodeTarget(
  target: HTMLCanvasElement,
  quality: number,
  source: HTMLCanvasElement,
  size: number,
  useResized: boolean
): string | null {
  let pngCandidate: string | null = null;

  const webpRaw = target.toDataURL("image/webp", quality);
  const webpEncoded = toPrefixedIconData(webpRaw);
  if (webpEncoded?.startsWith("img_webp:")) {
    if (webpEncoded.length <= MAX_IMAGE_ICON_CHARS) {
      return webpEncoded;
    }
  } else if (webpEncoded?.startsWith("img_png:")) {
    pngCandidate = webpEncoded;
  }

  // Some browsers return PNG when asked for WebP; fall back to JPEG with warm paper background.
  const jpegCanvas = useResized ? drawScaledCopy(source, size, JPEG_FALLBACK_BG) : source;
  if (jpegCanvas) {
    const jpegRaw = jpegCanvas.toDataURL("image/jpeg", quality);
    const jpegEncoded = toPrefixedIconData(jpegRaw);
    if (jpegEncoded && jpegEncoded.length <= MAX_IMAGE_ICON_CHARS) {
      return jpegEncoded;
    }
  }

  if (pngCandidate && pngCandidate.length <= MAX_IMAGE_ICON_CHARS) {
    return pngCandidate;
  }

  return null;
}

/**
 * Compresses an HTMLCanvasElement into a prefixed base64 icon string
 * (`img_webp:`, `img_jpeg:`, or `img_png:`) guaranteed <= 15,500 characters.
 */
export function encodeCanvasToImageIconData(
  canvas: HTMLCanvasElement,
  fallbackLabel = "Custom Photo"
): EncodedImageIcon {
  const label = deriveFriendlyLabel(fallbackLabel);
  const has2d = Boolean(canvas.getContext?.("2d"));

  for (const size of TARGET_SIZES) {
    for (const quality of TARGET_QUALITIES) {
      const target = has2d ? drawScaledCopy(canvas, size) : canvas;
      if (!target) continue;
      const encoded = tryEncodeTarget(target, quality, canvas, size, has2d);
      if (encoded) {
        return { encodedData: encoded, label };
      }
    }
  }

  if (has2d) {
    const tinyJpeg = drawScaledCopy(canvas, 32, JPEG_FALLBACK_BG);
    if (tinyJpeg) {
      const encoded = toPrefixedIconData(tinyJpeg.toDataURL("image/jpeg", 0.35));
      if (encoded && encoded.length <= MAX_IMAGE_ICON_CHARS) {
        return { encodedData: encoded, label };
      }
    }
  }

  const fallbackPng = toPrefixedIconData(canvas.toDataURL("image/png"));
  if (fallbackPng && fallbackPng.length <= MAX_IMAGE_ICON_CHARS) {
    return { encodedData: fallbackPng, label };
  }

  throw new Error(`Image could not be compressed under ${MAX_IMAGE_ICON_CHARS} characters.`);
}

async function loadImageElement(file: File): Promise<HTMLImageElement> {
  const dataUrl = await new Promise<string>((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === "string") {
        resolve(reader.result);
      } else {
        reject(new Error("Could not read selected image file."));
      }
    };
    reader.onerror = () => reject(new Error("Could not read selected image file."));
    reader.readAsDataURL(file);
  });

  return new Promise<HTMLImageElement>((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error("Selected file is not a valid image."));
    img.src = dataUrl;
  });
}

/**
 * Loads an image File, center-crops it to a square, and encodes it strictly
 * within MAX_IMAGE_ICON_CHARS using WebP with JPEG/PNG fallback.
 */
export async function encodeImageFileToIconData(file: File): Promise<EncodedImageIcon> {
  const label = deriveFriendlyLabel(file.name);
  const canvas = document.createElement("canvas");
  canvas.width = TARGET_SIZES[0];
  canvas.height = TARGET_SIZES[0];
  const ctx = canvas.getContext("2d");
  if (!ctx) {
    throw new Error("Canvas 2D context is not available to encode image.");
  }

  if (typeof globalThis.createImageBitmap === "function") {
    const bitmap = await globalThis.createImageBitmap(file);
    try {
      const side = Math.min(bitmap.width, bitmap.height);
      const sx = Math.max(0, (bitmap.width - side) / 2);
      const sy = Math.max(0, (bitmap.height - side) / 2);
      ctx.drawImage(bitmap, sx, sy, side, side, 0, 0, canvas.width, canvas.height);
    } finally {
      bitmap.close?.();
    }
  } else {
    const img = await loadImageElement(file);
    const width = img.naturalWidth || img.width;
    const height = img.naturalHeight || img.height;
    const side = Math.min(width, height);
    const sx = Math.max(0, (width - side) / 2);
    const sy = Math.max(0, (height - side) / 2);
    ctx.drawImage(img, sx, sy, side, side, 0, 0, canvas.width, canvas.height);
  }

  return encodeCanvasToImageIconData(canvas, label);
}

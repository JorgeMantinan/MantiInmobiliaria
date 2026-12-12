"""Convierte los PNG generados por ComfyUI a WebP listos para frontend/public/media.

Uso: python media_convert.py <manifest.json>
manifest: lista de {"src": "...", "dst": "...", "ancho": 1024}
Idempotente: si dst existe, se omite. Pillow (Py311).
"""
import json
import sys
from pathlib import Path

from PIL import Image

def main() -> int:
    manifest = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    hechos = omitidos = 0
    fallos = []
    for item in manifest:
        src = Path(item["src"])
        dst = Path(item["dst"])
        ancho = int(item.get("ancho", 1024))
        if dst.exists():
            omitidos += 1
            continue
        if not src.exists():
            fallos.append(f"falta el PNG: {src}")
            continue
        try:
            dst.parent.mkdir(parents=True, exist_ok=True)
            img = Image.open(src).convert("RGB")
            if img.width > ancho:
                alto = round(img.height * ancho / img.width)
                img = img.resize((ancho, alto), Image.Resampling.LANCZOS)
            img.save(dst, "WEBP", quality=82, method=6)
            hechos += 1
        except Exception as exc:  # noqa: BLE001 - un PNG malo no debe parar el lote
            fallos.append(f"{src.name}: {exc}")
    print(f"convertidas={hechos} omitidas={omitidos} fallos={len(fallos)}")
    for f in fallos[:10]:
        print(" ", f)
    return 1 if fallos else 0

if __name__ == "__main__":
    sys.exit(main())

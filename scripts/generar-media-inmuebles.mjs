#!/usr/bin/env node
// Genera las12 fotos de cada vivienda con la IA local (ComfyUI + SD3.5 Medium)
// y las deja en frontend/public/media/inmuebles/<id>/NN.webp (WebP1024px).
//
// - Resumible: si el WebP ya existe no se vuelve a generar (re-ejecútalo tras
//   un corte y continúa donde estaba).
// - Todo local: ComfyUI en127.0.0.1:8188 y conversión con Pillow (Py311).
// - Prompts por tipo de inmueble (piso/casa/estudio/local/terreno) y por nivel
//   de precio, para que las fotos tengan VERDAD con lo que anuncia la ficha.
//
// Uso:
//   node scripts/generar-media-inmuebles.mjs                # todo lo que falta
//   node scripts/generar-media-inmuebles.mjs --solo=1,5     # sólo esas viviendas
//   node scripts/generar-media-inmuebles.mjs --solo-slot=3  # sólo la foto3
//   node scripts/generar-media-inmuebles.mjs --limite=12    # tope de imágenes
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const RAIZ = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const COMFY = "http://127.0.0.1:8188";
const MEDIA = path.join(RAIZ, "frontend", "public", "media", "inmuebles");
const TMP = path.join(os.tmpdir(), "opencode", "media-gen");
const PY = process.env.MEDIA_PYTHON || "C:\\AI-GAME\\Py311\\python.exe";
const CONVERT = path.join(RAIZ, "scripts", "media_convert.py");
const ANCHO = 1024;
const PASO_ANCHO = 1152;
const PASO_ALTO = 896;
const TIMEOUT_MS = 180_000;

const SUFIJO =
  ", professional real estate photography, photorealistic, high quality," +
  " natural daylight, wide angle, no people, no text";
const NEGATIVO = "text, watermark, signature, logo, people, blurry, low quality, deformed, distorted";

// ------------------------------------------------------------------ args
const args = process.argv.slice(2);
const argDe = (nombre) => {
  const p = args.find((a) => a.startsWith(`--${nombre}=`));
  return p ? p.slice(nombre.length + 3) : null;
};
const SOLO = argDe("solo") ? argDe("solo").split(",").map(Number) : null;
const SOLO_SLOT = argDe("solo-slot") ? Number(argDe("solo-slot")) : null;
const LIMITE = argDe("limite") ? Number(argDe("limite")) : Infinity;

// --------------------------------------------------------------- prompts
function tierDe(inm) {
  const p = Number(inm.precio);
  if (inm.estado === "ALQUILER") return p >= 1500 ? "lujo" : p >= 800 ? "medio" : "economico";
  return p >= 500000 ? "lujo" : p >= 200000 ? "medio" : "economico";
}

function decoro(inm) {
  const t = tierDe(inm);
  if (t === "lujo") return "elegant luxury interior design, designer furniture, premium materials";
  if (t === "medio") return "contemporary furnished home, cozy modern decor, warm tones";
  return "simple practical furnished home, clean and bright decor";
}

function fachada(inm) {
  const t = tierDe(inm);
  if (t === "lujo") return "elegant classic Spanish building with ornate balconies";
  if (t === "medio") return "contemporary residential apartment building";
  return "modest residential apartment block";
}

/** Los12 prompts de la vivienda, en el orden de la galería (R02). */
function slotsDe(inm) {
  const m = inm.municipio || "Spain";
  const d = decoro(inm);
  const t = tierDe(inm);
  const hab = Number(inm.habitaciones || 1);
  switch (inm.tipo) {
    case "CASA":
      return [
        `house exterior with front garden in ${m}, Spain, ${fachada(inm)}`,
        `living room with sofa and coffee table, ${d}, wooden floor`,
        `fully equipped modern kitchen with appliances, ${d}`,
        `master bedroom with double bed and wardrobe, ${d}`,
        hab >= 2 ? `second bedroom with bed and desk, ${d}` : `cozy bedroom with single bed, ${d}`,
        `bright bathroom with shower, sink and mirror, ${d}`,
        `covered terrace with outdoor furniture and table, ${d}`,
        `view from the terrace of a private garden with green lawn`,
        `dining room with table and chairs, ${d}`,
        t === "lujo" ? "private swimming pool and landscaped garden" : "backyard garden with barbecue area",
        t === "lujo" ? "outdoor lounge area next to the pool" : "parking space and driveway of a house",
        `house exterior at night with warm illuminated windows, ${m}, Spain`,
      ];
    case "LOCAL":
      return [
        `commercial storefront with large display windows on a street in ${m}, Spain`,
        "empty commercial space interior, open plan, bright and clean",
        `reception area of a commercial premises, ${d}`,
        "storage and warehouse area of a commercial local",
        "restrooms of a commercial premises, modern and clean",
        "interior of a shop with spotlights and display shelves",
        `street view of the commercial neighborhood in ${m}, Spain`,
        "large glass windows of a commercial local with natural light",
        "ceiling lighting and interior details of a commercial space",
        "entrance and access of a commercial local",
        "loading and delivery area of a commercial premises",
        `storefront at night illuminated in ${m}, Spain`,
      ];
    case "TERRENO":
      return [
        `empty buildable urban plot of land in ${m}, Spain, street view`,
        "urban plot with dry grass and boundary stones",
        "access road to a buildable urban plot",
        `surrounding buildings next to an empty urban plot in ${m}, Spain`,
        "wild vegetation and a tree on an urban plot",
        "neighborhood context around an empty plot of land",
        "corner of a buildable urban plot with sidewalk",
        "panoramic view of the area around a plot of land",
        "soil and ground detail of a buildable plot",
        "street frontage and sidewalk of an urban plot",
        "utility connections and fencing on an urban plot",
        `plot of land at sunset, ${m}, Spain`,
      ];
    case "ESTUDIO":
      return [
        `exterior facade of a small residential building in ${m}, Spain, ${fachada(inm)}`,
        `studio apartment open plan living area with sofa bed and kitchenette, ${d}`,
        `kitchenette with modern appliances in a studio apartment, ${d}`,
        `sleeping area with double bed and curtains, ${d}`,
        `study corner with desk and bookshelf, ${d}`,
        `compact modern bathroom with shower, ${d}`,
        "small balcony with a chair and potted plants",
        `view from the window of a studio apartment over ${m}, Spain`,
        `dining nook with a small table by the window, ${d}`,
        "entrance hall of the building with stairs and mailbox",
        "laundry area with washing machine, clean and bright",
        `residential facade at night with illuminated windows, ${m}, Spain`,
      ];
    default:
      // PISO, ATICO, DUPLEX
      return [
        `exterior facade of a ${fachada(inm)} in ${m}, Spain, street view`,
        `living room with sofa and dining area, ${d}, bright and spacious`,
        `fully equipped modern kitchen with appliances, ${d}`,
        `master bedroom with double bed and wardrobe, ${d}`,
        hab >= 2 ? `second bedroom with bed and desk, ${d}` : `home office corner with desk and shelf, ${d}`,
        `modern bathroom with shower, sink and large mirror, ${d}`,
        `balcony with outdoor chairs overlooking the street, ${m}, Spain`,
        `view from the apartment window over the city of ${m}, Spain, skyline`,
        `dining area with table and chairs, ${d}`,
        "entrance hall of the building with elevator and staircase",
        t === "lujo" ? "community swimming pool and garden area" : "underground parking garage and storage room",
        `residential facade at night with illuminated windows, ${m}, Spain`,
      ];
  }
}

// ------------------------------------------------------------ ComfyUI API
async function comfy(ruta, payload, timeoutMs = 60_000) {
  const init = payload
    ? { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(payload) }
    : {};
  const ctrl = new AbortController();
  const t = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const r = await fetch(COMFY + ruta, { ...init, signal: ctrl.signal });
    if (!r.ok) throw new Error(`HTTP ${r.status} en ${ruta}`);
    return await r.json();
  } finally {
    clearTimeout(t);
  }
}

const dormir = (ms) => new Promise((r) => setTimeout(r, ms));

function grafo(prompt, seed) {
  return {
    "4": { class_type: "CheckpointLoaderSimple", inputs: { ckpt_name: "sd3.5_medium.safetensors" } },
    "55": {
      class_type: "TripleCLIPLoader",
      inputs: { clip_name1: "clip_g.safetensors", clip_name2: "clip_l.safetensors", clip_name3: "t5xxl_fp8_e4m3fn.safetensors" },
    },
    "16": { class_type: "CLIPTextEncode", inputs: { text: prompt, clip: ["55", 0] } },
    "40": { class_type: "CLIPTextEncode", inputs: { text: NEGATIVO, clip: ["55", 0] } },
    "53": { class_type: "EmptySD3LatentImage", inputs: { width: PASO_ANCHO, height: PASO_ALTO, batch_size: 1 } },
    "3": {
      class_type: "KSampler",
      inputs: {
        seed, steps: 24, cfg: 4.0, sampler_name: "euler", scheduler: "sgm_uniform", denoise: 1.0,
        model: ["4", 0], positive: ["16", 0], negative: ["40", 0], latent_image: ["53", 0],
      },
    },
    "8": { class_type: "VAEDecode", inputs: { samples: ["3", 0], vae: ["4", 2] } },
    "9": { class_type: "SaveImage", inputs: { filename_prefix: "manti_media", images: ["8", 0] } },
  };
}

async function generarImagen(prompt, seed) {
  const resp = await comfy("/prompt", { prompt: grafo(prompt, seed), client_id: "manti-media" }, 30_000);
  if (resp.node_errors && Object.keys(resp.node_errors).length > 0) {
    throw new Error(`errores de nodo: ${JSON.stringify(resp.node_errors).slice(0, 300)}`);
  }
  const pid = resp.prompt_id;
  const limite = Date.now() + TIMEOUT_MS;
  while (Date.now() < limite) {
    const hist = await comfy(`/history/${pid}`, null, 30_000);
    const entry = hist[pid];
    if (entry) {
      const estado = entry.status || {};
      if (estado.completed) {
        for (const salida of Object.values(entry.outputs || {})) {
          for (const img of salida.images || []) {
            const q = new URLSearchParams({
              filename: img.filename,
              subfolder: img.subfolder || "",
              type: img.type || "output",
            });
            const ctrl = new AbortController();
            const t = setTimeout(() => ctrl.abort(), 120_000);
            try {
              const r = await fetch(`${COMFY}/view?${q}`, { signal: ctrl.signal });
              if (!r.ok) throw new Error(`HTTP ${r.status} en /view`);
              return Buffer.from(await r.arrayBuffer());
            } finally {
              clearTimeout(t);
            }
          }
        }
        throw new Error("la ejecución no devolvió imágenes");
      }
      if (estado.status_str === "error") {
        throw new Error(`ComfyUI error: ${JSON.stringify(estado.messages || []).slice(0, 300)}`);
      }
    }
    await dormir(1000);
  }
  throw new Error(`timeout de ${TIMEOUT_MS / 1000}s`);
}

// ----------------------------------------------------------------- main
function consultarInmuebles() {
  const q =
    "SELECT id, tipo, estado, precio, habitaciones, municipio FROM inmuebles ORDER BY id";
  const out = spawnSync(
    "docker",
    ["exec", "manti-postgres", "psql", "-U", "manti", "-d", "manti", "-t", "-A", "-F", "|", "-c", q],
    { encoding: "utf8", maxBuffer: 8 * 1024 * 1024 },
  );
  if (out.status !== 0) {
    console.error(`No se pudo consultar la BD (¿docker compose up -d?): ${out.stderr || out.error}`);
    process.exit(1);
  }
  return out.stdout
    .split("\n")
    .map((l) => l.trim())
    .filter(Boolean)
    .map((l) => {
      const [id, tipo, estado, precio, habitaciones, municipio] = l.split("|");
      return { id: Number(id), tipo, estado, precio, habitaciones, municipio };
    });
}

function convertir(manifest) {
  if (manifest.length === 0) return;
  const ruta = path.join(TMP, `manifest-${Date.now()}.json`);
  fs.writeFileSync(ruta, JSON.stringify(manifest), "utf8");
  const out = spawnSync(PY, [CONVERT, ruta], { encoding: "utf8" });
  if (out.stdout) process.stdout.write(`[convert] ${out.stdout}`);
  if (out.status !== 0) {
    console.error(`[convert] fallo: ${(out.stderr || "").slice(0, 400)}`);
  }
}

async function main() {
  fs.mkdirSync(TMP, { recursive: true });
  try {
    await comfy("/system_stats", null, 5_000);
  } catch (e) {
    console.error(`ComfyUI no responde en ${COMFY}: ${e.message}`);
    process.exit(1);
  }

  const inmuebles = consultarInmuebles().filter((i) => !SOLO || SOLO.includes(i.id));
  console.log(`Viviendas a procesar: ${inmuebles.length}`);

  let hechas = 0;
  let omitidas = 0;
  let fallos = 0;
  let enEsteRun = 0;
  let pendientes = [];

  for (const inm of inmuebles) {
    const dir = path.join(MEDIA, String(inm.id));
    const slots = slotsDe(inm);
    for (let n = 1; n <= slots.length; n++) {
      if (SOLO_SLOT && n !== SOLO_SLOT) continue;
      if (enEsteRun >= LIMITE) break;
      const nn = String(n).padStart(2, "0");
      const dst = path.join(dir, `${nn}.webp`);
      if (fs.existsSync(dst)) {
        omitidas++;
        continue;
      }
      fs.mkdirSync(dir, { recursive: true });
      const png = path.join(TMP, `${inm.id}_${nn}.png`);
      let listo = fs.existsSync(png);
      if (!listo) {
        const prompt = `${slots[n - 1]}${SUFIJO}`;
        const semilla = inm.id * 1000 + n;
        const intentos = [semilla, semilla + 500000];
        for (let i = 0; i < intentos.length && !listo; i++) {
          try {
            const t0 = Date.now();
            const bytes = await generarImagen(prompt, intentos[i]);
            fs.writeFileSync(png, bytes);
            console.log(
              `[gen] inm ${inm.id} foto ${nn} (${++enEsteRun}${LIMITE === Infinity ? "" : "/" + LIMITE}) ` +
                `${((Date.now() - t0) / 1000).toFixed(1)}s seed=${intentos[i]}`,
            );
            listo = true;
          } catch (e) {
            console.error(`[gen] inm ${inm.id} foto ${nn} intento ${i + 1}: ${e.message}`);
            if (i === intentos.length - 1) {
              fallos++;
              fs.appendFileSync(path.join(TMP, "fallos.log"), `${inm.id}_${nn}: ${e.message}\n`);
            }
            await dormir(2000);
          }
        }
      }
      if (listo) {
        pendientes.push({ src: png, dst, ancho: ANCHO });
        hechas++;
      }
      if (pendientes.length >= 10) {
        convertir(pendientes);
        pendientes = [];
      }
      if (enEsteRun >= LIMITE) break;
    }
    if (enEsteRun >= LIMITE) break;
  }

  convertir(pendientes);
  console.log(
    `DONE generadas=${hechas} omitidas(ya existían)=${omitidas} fallos=${fallos}` +
      (fallos > 0 ? ` (ver ${path.join(TMP, "fallos.log")}; re-ejecuta para reintentar)` : ""),
  );
  process.exit(fallos > 0 ? 1 : 0);
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});

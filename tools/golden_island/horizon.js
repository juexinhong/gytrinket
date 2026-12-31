// Cyclic relief for the Island sky. The channels store depth, facing,
// emissive trim and coverage. The shader supplies the light and water.
// Node.js, built-ins only. With no arguments, verify the existing relief.
'use strict'
const fs = require('node:fs')
const zlib = require('node:zlib')
const path = require('node:path')
// Use --write to regenerate the default. Use --aurora <output.png> for a pack.
const args = process.argv.slice(2)
const quietSea = args[0] === '--aurora'
const write = args[0] === '--write'
if (args.length !== 0 && !(write && args.length === 1) && !(quietSea && args.length === 2)) {
  throw new Error('Usage: node horizon.js [--write | --aurora <output.png>]')
}
const main = path.resolve(
  __dirname,
  '../../main/resources/assets/gytrinket/textures/environment/island_horizon.png',
)
const output = quietSea ? path.resolve(args[1]) : main
if (quietSea && output.toLowerCase() === main.toLowerCase())
  throw new Error('Select a separate texture for the optional pack')
const W = 8192,
  H = 384,
  AA = 2
const width = W * AA,
  height = H * AA
const pix = Buffer.alloc(width * height * 4)
const clamp = (x) => Math.max(0, Math.min(1, x))
const smooth = (x) => {
  x = clamp(x)
  return x * x * (3 - 2 * x)
}
const scale = W / 360
const gate = 188.75 * scale
const lit = [0.97, 0.86, 0.91]
const shade = [0.78, 0.07, 0]
const slate = [0.89, 0.29, 0]
const cold = [0.83, 0.49, 0.035]
const pale = [0.93, 0.72, 0.16]
function hash(x) {
  let z = Math.imul((x | 0) ^ 0x5917d8fd, 0x45d9f3b)
  z = Math.imul(z ^ (z >>> 16), 0x45d9f3b)
  return ((z ^ (z >>> 16)) >>> 0) / 4294967296
}
function noise(x, s = 0) {
  const n = Math.floor(x),
    f = x - n
  const v = 0.38 * smooth(f) + 0.62 * f
  return (1 - v) * hash(n + s) + v * hash(n + s + 1)
}
function ridge(x, s) {
  return (
    noise(x / 78, s) * 0.37 +
    noise(x / 35, s + 67) * 0.25 +
    noise(x / 15, s + 39) * 0.17 +
    noise(x / 6.3, s + 287) * 0.107 +
    noise(x / 3.1, s + 193) * 0.068 +
    noise(x / 1.42, s + 115) * 0.035
  )
}
function dot(x, y, r, g, b) {
  if (y < 0 || y >= height) return
  x = (x + width) % width
  const p = (y * width + x) * 4
  pix[p] = Math.round(clamp(r) * 255)
  pix[p + 1] = Math.round(clamp(g) * 255)
  pix[p + 2] = Math.round(clamp(b) * 255)
  pix[p + 3] = 255
}
// Each interval is an individually placed, eroded headland. The water
// remains open between the intervals and beneath the eclipse.
function crag(deg, span, peak, depth, key, rimDir, footing = false) {
  const count = Math.ceil(span * scale * AA)
  const mid = Math.round(deg * scale * AA)
  const level = new Float32Array(2 * count + 5)
  const peakAt = (x) => {
    const q = x / count,
      t = x / AA
    const taper = smooth((1 - Math.abs(q)) / 0.6)
    const shape = Math.max(0, 1.05 - 0.96 * Math.abs(q)) * (0.76 + 0.31 * noise(t / 107, key + 17))
    const sharp = 1 - Math.abs(2 * noise(t / 58, key + 161) - 1)
    return Math.max(
      0,
      taper * peak * (0.23 + shape) * (0.15 + 1.54 * (ridge(t, key) - 0.16) + 0.13 * sharp * sharp) +
        (noise(t / 4, key + 314) - 0.56) * 1.6 -
        1.4,
    )
  }
  for (let i = 0; i < level.length; i++) level[i] = peakAt(i - count - 2)
  for (let x = -count; x < count; x++) {
    const j = x + count + 2,
      h = level[j],
      t = x / AA,
      ledge = depth > 0.48 ? 1.2 : 0.55
    const slope = (level[j - 2] - level[j + 2]) * 0.5
    const face = (level[Math.max(0, j - 12)] - level[Math.min(level.length - 1, j + 12)]) / 12
    const forward = clamp(0.43 + rimDir * (0.34 * face + 0.17 * slope))
    const stone = 0.54 * noise(t / 5.42, key + 142) + 0.46 * noise(t / 17.31, key + 171)
    const delta = Math.abs((mid + x) / (scale * AA) - 188.75)
    const strait = quietSea || footing ? 1 : smooth((delta - 16) / 6) + smooth((11 - delta) / 4)
    const maxY = Math.round((Math.max(0, h) * strait * AA) / ledge) * ledge
    for (let y = 0; y < maxY; y++) {
      const u = y / AA,
        rel = h - u
      const stair = u + 0.22 * t + 3.73 * noise(t / 55, key + 12)
      const groove =
        0.62 * noise((t + 0.21 * rel) / 11, key + 528) + 0.38 * noise((t + 0.23 * rel) / 3.25, key + 812)
      const tex = noise(stair * 0.14, key + 115)
      const seam = rel < 1.6 && forward > 0.48
      const shade = clamp(
        0.076 +
          0.15 * tex +
          Math.max(0, groove - 0.21) * 0.37 +
          stone * 0.14 +
          forward * (0.35 + 0.24 * groove) * Math.exp(-Math.max(0, rel) * 0.033) +
          (seam ? 0.22 : 0),
      )
      dot(mid + x, y, depth, shade, 0)
    }
  }
}
function rangeSet(centres, seed) {
  let i = 0
  for (const [a, w, h, d] of centres) crag(a, w, h, d, seed + Math.imul(i++, 163), a > 188.75 ? 1 : -1)
}
rangeSet(
  [
    [34, 22, 44, 0.23],
    [71, 23, 66, 0.24],
    [119, 21, 41, 0.23],
    [148, 26, 83, 0.2],
    [167, 26, 58, 0.22],
    [213, 24, 72, 0.2],
    [236, 17, 102, 0.21],
    [278, 19, 47, 0.19],
    [310, 20, 44, 0.19],
    [2, 13, 18, 0.19],
  ],
  300,
)
rangeSet(
  [
    [26, 15, 32, 0.45],
    [65, 15, 48, 0.46],
    [76, 21, 78, 0.44],
    [128, 7, 17, 0.44],
    [148, 15, 57, 0.39],
    [165, 10, 105, 0.38],
    [176, 11, 41, 0.43],
    [198, 11, 36, 0.37],
    [214, 21, 87, 0.4],
    [222, 13, 51, 0.39],
    [251, 9, 23, 0.39],
    [284, 15, 30, 0.42],
    [302, 9, 22, 0.4],
    [314, 15, 26, 0.43],
  ],
  6155,
)
rangeSet(
  [
    [36, 15, 27, 0.66],
    [73, 11, 39, 0.68],
    [108, 6, 7, 0.51],
    [154, 12, 56, 0.63],
    [171, 11, 64, 0.63],
    [179.3, 6, 23, 0.62],
    [206, 12, 79, 0.67],
    [222, 8, 35, 0.68],
    [240, 8, 20, 0.62],
    [270, 7, 9, 0.52],
    [284, 6, 15, 0.56],
    [310, 8, 23, 0.61],
  ],
  9705,
)

function archiveGate() {
  // Ruined passage under the northern star stream. The halves have unequal
  // spring lines and different breaks. No part of the silhouette repeats.
  const unit = 1.045
  function poly(points, c) {
    const pp = points.map(([x, y]) => [(gate + unit * x) * AA, unit * y * AA])
    const ymin = Math.max(0, Math.floor(Math.min(...pp.map((p) => p[1]))))
    const ymax = Math.min(height, Math.ceil(Math.max(...pp.map((p) => p[1]))))
    for (let y = ymin; y < ymax; y++) {
      const xs = []
      for (let j = 0; j < pp.length; j++) {
        const [x1, y1] = pp[j],
          [x2, y2] = pp[(j + 1) % pp.length]
        if (y1 <= y + 0.5 != y2 <= y + 0.5) xs.push(x1 + ((x2 - x1) * (y + 0.5 - y1)) / (y2 - y1))
      }
      xs.sort((a, b) => a - b)
      for (let j = 0; j + 1 < xs.length; j += 2)
        for (let x = Math.round(xs[j]); x < Math.round(xs[j + 1]); x++) dot(x, y, ...c)
    }
  }
  const face = (s, pts, c) =>
    poly(
      pts.map(([x, y]) => [s * x, y]),
      c,
    )
  const panel = (s, x, y, w, h, c) =>
    face(
      s,
      [
        [x, y],
        [x + w, y],
        [x + w, y + h],
        [x, y + h],
      ],
      c,
    )
  const stroke = (s, x, y, X, Y, w, c) => {
    const d = Math.hypot(X - x, Y - y)
    if (!d) return
    const a = ((Y - y) * w) / (2 * d),
      b = ((X - x) * w) / (2 * d)
    face(
      s,
      [
        [x - a, y + b],
        [X - a, Y + b],
        [X + a, Y - b],
        [x + a, y - b],
      ],
      c,
    )
  }
  function tooth(s, x, y, a, b, c = slate) {
    face(
      s,
      [
        [x - a, y],
        [x, y + b],
        [x + a, y],
        [x, y - b * 0.25],
      ],
      c,
    )
    face(
      s,
      [
        [x - a, y],
        [x, y + b],
        [x, y - b * 0.25],
      ],
      cold,
    )
  }
  const ribbon = [0.88, 0.64, 0.72]
  const black = [1, 0.015, 0]
  function finial(s, x, y, w, h) {
    const q = w / 2
    panel(s, x - q, y, w, h * 0.57, shade)
    panel(s, x - q, y, 2.2, h * 0.57, cold)
    panel(s, x - q * 1.2, y + h * 0.48, w * 1.2, 2, cold)
    panel(s, x - q * 0.3, y + h * 0.13, 1.5, h * 0.31, pale)
    tooth(s, x, y + h * 0.55, q, h * 0.45)
    stroke(s, x - q, y + h * 0.55, x, y + h, 1, pale)
  }
  function bridgeHead(s, x, y, width) {
    face(
      s,
      [
        [x, y - 1],
        [x + width, y - 1],
        [x + width, 4],
        [x + width - 2, 4],
        [x + width - 3, 21],
        [x + width - 6, y - 23],
        [x + width * 0.7, y - 13],
        [x + width * 0.49, y - 8],
        [x + width * 0.32, y - 14],
        [x + 7, y - 22],
        [x + 3, y - 34],
        [x + 2, 7],
        [x, 7],
      ],
      slate,
    )
    panel(s, x, y, width, 4, cold)
    panel(s, x + 2, 3, 4, y, shade)
    panel(s, x, 1, 2.3, y + 4, cold)
    panel(s, x - 2, y - 4, 13, 3, slate)
  }
  for (const s of [-1, 1]) {
    const left = s < 0,
      cut = left ? 172 : 125
    // Foothills, submerged stairs, and the scraps of a former approach.
    if (left) {
      bridgeHead(s, 137, 86, 67)
      bridgeHead(s, 199, 86, 53)
      face(
        s,
        [
          [248, 85],
          [263, 88],
          [274, 84],
          [276, 81],
          [288, 76],
          [291, 72],
          [285, 65],
          [268, 69],
          [262, 61],
          [256, 37],
          [251, 22],
        ],
        slate,
      )
      stroke(s, 250, 89, 270, 88, 2.2, cold)
      stroke(s, 270, 87, 291, 74, 2, cold)
      face(
        s,
        [
          [295, 70],
          [314, 42],
          [310, 32],
          [298, 48],
          [290, 58],
        ],
        shade,
      )
    } else {
      face(
        s,
        [
          [135, 4],
          [135, 64],
          [157, 69],
          [176, 66],
          [180, 61],
          [177, 58],
          [183, 54],
          [168, 55],
          [159, 50],
          [146, 27],
          [146, 8],
        ],
        slate,
      )
      panel(s, 147, 67, 31, 3, cold)
      stroke(s, 178, 68, 184, 61, 1.5, pale)
      face(
        s,
        [
          [186, 48],
          [190, 58],
          [199, 53],
          [193, 44],
        ],
        slate,
      )
      face(
        s,
        [
          [214, 9],
          [218, 41],
          [215, 51],
          [223, 66],
          [224, 58],
          [229, 53],
          [236, 53],
          [238, 41],
          [250, 12],
        ],
        slate,
      )
      panel(s, 218, 15, 4, 32, shade)
      panel(s, 221, 38, 17, 3, cold)
      stroke(s, 224, 57, 229, 51, 1.5, pale)
    }
    if (left) finial(s, 201, 84, 12, 61)
    finial(s, 151, left ? 74 : 64, 11, left ? 85 : 33)
    face(
      s,
      [
        [66, 0],
        [76, 10],
        [73, 17],
        [81, 21],
        [76, 24],
        [87, 46],
        [90, 51],
        [105, 48],
        [126, 54],
        [136, 48],
        [142, 31],
        [162, 22],
        [191, 15],
        [219, 0],
      ],
      slate,
    )
    for (let u = 0; u < 43; u++) {
      const x = 64 + hash(u + 13 * s) * 165
      const y = 9 + 35 * Math.exp(-Math.pow((x - 117) / 50, 2)) + hash(u + 170 + s) * 12
      const w = 4 + hash(u + 91) * 12
      face(
        s,
        [
          [x - w, 3],
          [x - w * 0.7, y - 3],
          [x, y + hash(u + 9) * 5],
          [x + w, y * 0.57],
          [x + w, 0],
        ],
        [0.7 + hash(u + 321) * 0.23, hash(u + 24) * 0.45, 0],
      )
    }
    // Ribbed square tower, deep shadow facing the sea, broken uphill stair.
    face(
      s,
      [
        [77, 40],
        [83, 79],
        [88, 88],
        [89, cut + 5],
        [122, cut - 4],
        [128, 99],
        [137, 70],
        [143, 42],
      ],
      shade,
    )
    panel(s, 90, 43, 34, cut - 43, slate)
    panel(s, 92, 47, 16, cut - 48, black)
    panel(s, 96, 54, 9, cut - 62, cold)
    for (const x of [91, 98, 104, 111, 119]) {
      const base = 57 + hash(x + s) * 28
      panel(s, x, base, 3, cut - base, shade)
      panel(s, x, base, 1, cut - base, pale)
    }
    face(
      s,
      [
        [82, 39],
        [82, 84],
        [88, 98],
        [88, cut - 14],
        [93, cut - 2],
        [92, 85],
        [88, 48],
      ],
      cold,
    )
    for (const y of [48, 57, cut - 24, cut - 19, cut - 6, cut]) {
      panel(s, 84, y, 45, 3.7, shade)
      panel(s, 84, y + 2.7, 43, 1.65, cold)
    }
    panel(s, 87, cut - 18, 2.8, 13, ribbon)
    panel(s, 94, cut - 18, 1.3, 11, cold)
    panel(s, 109, cut - 18, 2.9, 14, shade)
    finial(s, 130, cut - 58, 13, left ? 122 : 71)
    finial(s, 144, left ? 61 : 42, 12, left ? 100 : 74)
    face(
      s,
      [
        [121, 70],
        [142, 76],
        [142, 86],
        [127, 139],
        [120, 151],
      ],
      slate,
    )
    stroke(s, 142, 86, 126, 143, 1.6, cold)
    // Concentric pointed arch, made of individually cut voussoirs.
    function radial(t, w) {
      return [90 + w - 92 * t * t, cut + (left ? 141 : 178) * (t - 0.086 * t * t) + w * t * 0.63]
    }
    function band(a, b, u, v, col) {
      face(s, [radial(a, u), radial(b, u), radial(b, v), radial(a, v)], col)
    }
    const n = left ? 16 : 12
    for (let i = 0; i < n; i++) {
      const a = i / 18,
        b = (i + 0.987) / 18
      band(a, b, -6, 24, shade)
      band(a, b, -6, -2, cold)
      band(a, b, -6, -3.6, i % 5 === 1 ? lit : i % 5 === 2 || i % 5 === 0 ? ribbon : cold)
      band(a, b, 1.4, 4.3, cold)
      band(a, b, 5, 16, [0.88, 0.18 + 0.19 * hash(i + 8 * s), 0])
      band(a, b, 17, 19, cold)
      if (i % 3 === 2) {
        band(a + 0.007, b - 0.014, 21, 27, slate)
        band(a + 0.015, b - 0.023, 24, 26, pale)
      }
      band(a, a + 0.004, 4.4, 20, black)
    }
    for (let j = 0; j < (left ? 4 : 3); j++) {
      const p = radial((j + 0.58) * 0.22, 19)
      finial(s, p[0] + 3, p[1] - 14, 8, 24 + (left ? 26 : 12) * hash(j - 9 * s))
    }
    if (left) {
      finial(s, 104, 159, 21, 117)
      finial(s, 118, 161, 12, 66)
      finial(s, 136, 128, 7, 44)
      stroke(s, 88, 61, 89, 151, 2.0, ribbon)
      band(0.914, 0.947, 0, 11, cold)
      band(0.967, 0.977, 4, 10, ribbon)
      tooth(s, 10, 312, 2.7, 6, cold)
    } else {
      band(0.708, 0.764, -3, 16, slate)
      band(0.708, 0.764, -4, -1, ribbon)
      band(0.792, 0.817, 5, 15, cold)
      finial(s, 110, 125, 15, 94)
      stroke(s, 90, 64, 90, 100, 1.6, ribbon)
    }
    // Corroded facing and flecks of gilt tooling on the joining blocks.
    for (let i = 0; i < 13; i++) {
      const x = 61 + hash(i + 8 * s) * 110,
        y = 25 + hash(i + 54 * s) * 48
      panel(s, x, y, 2 + hash(i * 7) * 4, 1.6, i % 3 ? cold : ribbon)
    }
    for (let i = 0; i < 13; i++) {
      const x = 12 + hash(i + 34 * s) * (left ? 54 : 105),
        y = left ? 264 + hash(i + 53 * s) * 62 : 214 + hash(i + 223 * s) * 87
      if ((i % 3 === 0) === left)
        tooth(s, x, y, 1 + hash(i + 35) * 2, 1.5 + hash(i + 3) * 4, i % 2 ? slate : cold)
    }
  }
  // Broken arcades rest on broad tidal shelves. Weathering pitches down
  // into the water on opposite bearings. A handful of gold insets catch light.
  for (const side of [-1, 1]) {
    const outer = side === -1 ? 253 : 226
    const roof = side === -1 ? 86 : 68
    for (const bridge of side === -1 ? [203, 253] : []) {
      const end = bridge === outer
      const w = end ? 10 : 7.5
      const top = end ? roof + 5 : roof - 5
      face(
        side,
        [
          [bridge - w, 5],
          [bridge - w + 3, top - 13],
          [bridge - w + 6, top],
          [bridge + w - 1, top],
          [bridge + w + 4, top - 36],
          [bridge + w + 9, 15],
          [bridge + w + 15, 5],
        ],
        end ? slate : shade,
      )
      panel(side, bridge - w + 2, 17, 2, roof - 24, cold)
      panel(side, bridge - w, roof - 9, 2.1 * w, 3, cold)
      for (let i = 0; i < 13; i++) {
        const gap = hash(i + bridge) * 38 + 5,
          z = 7 + hash(221 + bridge * i) * 16
        face(
          side,
          [
            [bridge - gap, 0],
            [bridge - 0.35 * gap, z - 8],
            [bridge - 2, z + 13],
            [bridge + gap * 0.4, z - 6],
            [bridge + gap, 0],
          ],
          [0.67 + 0.1 * hash(i + 41), 0.23 + 0.36 * hash(i + 501), 0],
        )
      }
    }
    for (let i = 0; i < (side === -1 ? 12 : 3); i++) {
      const x = 152 + hash(i + 775 + side * 77) * (side === -1 ? outer - 155 : 18)
      panel(side, x, roof + 3, 3.4, 3 + hash(i + 48) * 5, shade)
    }
    panel(side, 89, 63, 1.88, side === -1 ? 27 : 17, ribbon)
  }
  for (const [x, y, w, h, s] of [
    [183.45, 84, 48, 0.73, -1],
    [193.98, 55, 34, 0.69, 1],
    [179.52, 54, 27, 0.71, -1],
    [177.09, 52, 29, 0.71, -1],
    [175, 31, 32, 0.64, -1],
    [174.52, 43, 46, 0.68, -1],
    [197.07, 35, 18, 0.65, 1],
    [199.25, 32, 22, 0.74, 1],
    [200.08, 33, 22, 0.62, 1],
    [201.76, 19, 14, 0.73, 1],
  ]) {
    crag(x, y / scale, h, w, 1137 + Math.round(x * 32), s, true)
  }
}
if (!quietSea) archiveGate()

// Downsample coverage separately. Sampling uses premultiplied channels.
const raw = Buffer.alloc(H * (W * 4 + 1))
for (let y = 0; y < H; y++)
  for (let x = 0; x < W; x++) {
    const k = y * (W * 4 + 1) + 1 + x * 4
    for (let i = 0; i < 4; i++) {
      let sum = 0
      for (let b = 0; b < AA; b++)
        for (let a = 0; a < AA; a++) sum += pix[((AA * y + b) * width + AA * x + a) * 4 + i]
      raw[k + i] = Math.round(sum / (AA * AA))
    }
  }
// The last row is outside the visible relief. Its first alpha value
// controls the gate light for both the sky and its reflection.
raw[(H - 1) * (W * 4 + 1) + 4] = quietSea ? 0 : 255
function chunk(type, data) {
  const out = Buffer.alloc(data.length + 12)
  out.writeUInt32BE(data.length)
  out.write(type, 4)
  data.copy(out, 8)
  let c = 0xffffffff
  for (let i = 4; i < out.length - 4; i++) {
    c ^= out[i]
    for (let b = 0; b < 8; b++) c = (c >>> 1) ^ (c & 1 ? 0xedb88320 : 0)
  }
  out.writeUInt32BE((c ^ 0xffffffff) >>> 0, out.length - 4)
  return out
}
const head = Buffer.alloc(13)
head.writeUInt32BE(W, 0)
head.writeUInt32BE(H, 4)
head[8] = 8
head[9] = 6
const data = Buffer.concat([
  Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
  chunk('IHDR', head),
  chunk('IDAT', zlib.deflateSync(raw, { level: 9 })),
  chunk('IEND', Buffer.alloc(0)),
])

if (write || quietSea) {
  fs.mkdirSync(path.dirname(output), { recursive: true })
  fs.writeFileSync(output, data)
  console.log('Wrote ' + output)
} else {
  // Different releases of zlib may encode the same pixels differently.
  const old = fs.readFileSync(main)
  if (!old.subarray(0, 33).equals(data.subarray(0, 33))) throw new Error('Unexpected relief header')
  let parts = []
  for (let i = 8; i < old.length; ) {
    const n = old.readUInt32BE(i)
    const kind = old.toString('ascii', i + 4, i + 8)
    const body = old.subarray(i + 8, i + n + 8)
    if (!chunk(kind, body).equals(old.subarray(i, i + n + 12))) throw new Error('Bad PNG chunk: ' + kind)
    if (kind === 'IDAT') parts.push(body)
    i += n + 12
  }
  if (!parts.length || !zlib.inflateSync(Buffer.concat(parts)).equals(raw))
    throw new Error('Relief has changed. Check horizon.js before using --write.')
  console.log('OK ' + W + ' x ' + H + ' horizon data')
}

import type { SoundCue } from './cues'
import { soundEnabled } from './soundSetting'

/*
 * Table sounds, synthesised with the Web Audio API: no audio files to download or license.
 * A card is a short burst of filtered noise, a chip is a pair of high, quickly fading
 * partials, a knock is a low thump. Cues are built from those three.
 */

type AudioContextCtor = typeof AudioContext

let context: AudioContext | null = null
let master: GainNode | null = null
let noise: AudioBuffer | null = null

function audio(): { ctx: AudioContext; out: GainNode } | null {
  if (typeof window === 'undefined') {
    return null
  }
  if (context === null) {
    const Ctor: AudioContextCtor | undefined =
      window.AudioContext ?? (window as unknown as { webkitAudioContext?: AudioContextCtor }).webkitAudioContext
    if (Ctor === undefined) {
      return null
    }
    context = new Ctor()
    master = context.createGain()
    master.gain.value = 0.5
    master.connect(context.destination)
  }
  if (context.state === 'suspended') {
    // Browsers keep audio suspended until the user has interacted with the page.
    void context.resume()
  }
  return master === null ? null : { ctx: context, out: master }
}

function noiseBuffer(ctx: AudioContext): AudioBuffer {
  if (noise === null) {
    noise = ctx.createBuffer(1, ctx.sampleRate, ctx.sampleRate)
    const data = noise.getChannelData(0)
    for (let i = 0; i < data.length; i++) {
      data[i] = Math.random() * 2 - 1
    }
  }
  return noise
}

/** A burst of band-passed noise whose centre frequency slides from `from` to `to`. */
function swish(ctx: AudioContext, out: AudioNode, at: number, seconds: number, from: number, to: number, level: number) {
  const source = ctx.createBufferSource()
  source.buffer = noiseBuffer(ctx)
  const filter = ctx.createBiquadFilter()
  filter.type = 'bandpass'
  filter.Q.value = 1.2
  filter.frequency.setValueAtTime(from, at)
  filter.frequency.exponentialRampToValueAtTime(to, at + seconds)
  const gain = ctx.createGain()
  gain.gain.setValueAtTime(0.0001, at)
  gain.gain.exponentialRampToValueAtTime(level, at + 0.006)
  gain.gain.exponentialRampToValueAtTime(0.0001, at + seconds)
  source.connect(filter).connect(gain).connect(out)
  source.start(at, Math.random() * 0.5, seconds + 0.02)
}

/** A pitched blip: `type` wave falling (or holding) from `from` to `to`. */
function blip(
  ctx: AudioContext,
  out: AudioNode,
  at: number,
  seconds: number,
  from: number,
  to: number,
  level: number,
  type: OscillatorType = 'sine',
) {
  const oscillator = ctx.createOscillator()
  oscillator.type = type
  oscillator.frequency.setValueAtTime(from, at)
  oscillator.frequency.exponentialRampToValueAtTime(to, at + seconds)
  const gain = ctx.createGain()
  gain.gain.setValueAtTime(0.0001, at)
  gain.gain.exponentialRampToValueAtTime(level, at + 0.004)
  gain.gain.exponentialRampToValueAtTime(0.0001, at + seconds)
  oscillator.connect(gain).connect(out)
  oscillator.start(at)
  oscillator.stop(at + seconds + 0.02)
}

/** One card snapping onto the felt. */
function cardFlick(ctx: AudioContext, out: AudioNode, at: number) {
  swish(ctx, out, at, 0.075, 3200 + Math.random() * 600, 1400, 0.5)
  blip(ctx, out, at, 0.03, 220, 140, 0.12)
}

/** One clay chip landing on another. */
function chipClick(ctx: AudioContext, out: AudioNode, at: number, level = 0.22) {
  const pitch = 1900 + Math.random() * 500
  blip(ctx, out, at, 0.05, pitch, pitch * 0.96, level, 'triangle')
  blip(ctx, out, at, 0.035, pitch * 1.52, pitch * 1.48, level * 0.6)
  swish(ctx, out, at, 0.025, 5200, 3800, level * 0.5)
}

/** Knuckles on the table. */
function knock(ctx: AudioContext, out: AudioNode, at: number) {
  blip(ctx, out, at, 0.07, 170, 80, 0.55)
  swish(ctx, out, at, 0.03, 900, 400, 0.18)
}

function several(count: number, gap: number, jitter: number, at: number, play: (time: number) => void) {
  for (let i = 0; i < count; i++) {
    play(at + i * gap + Math.random() * jitter)
  }
}

const CUES: Record<SoundCue, (ctx: AudioContext, out: AudioNode, at: number) => number> = {
  deal: (ctx, out, at) => {
    several(4, 0.095, 0.015, at, (time) => cardFlick(ctx, out, time))
    return 0.42
  },
  flop: (ctx, out, at) => {
    several(3, 0.12, 0.01, at, (time) => cardFlick(ctx, out, time))
    return 0.4
  },
  card: (ctx, out, at) => {
    cardFlick(ctx, out, at)
    return 0.15
  },
  check: (ctx, out, at) => {
    knock(ctx, out, at)
    knock(ctx, out, at + 0.12)
    return 0.25
  },
  chips: (ctx, out, at) => {
    several(4, 0.05, 0.02, at, (time) => chipClick(ctx, out, time))
    return 0.28
  },
  allIn: (ctx, out, at) => {
    blip(ctx, out, at, 0.16, 120, 60, 0.5)
    several(12, 0.04, 0.02, at + 0.02, (time) => chipClick(ctx, out, time, 0.26))
    return 0.6
  },
  fold: (ctx, out, at) => {
    swish(ctx, out, at, 0.2, 1500, 450, 0.22)
    return 0.22
  },
  turn: (ctx, out, at) => {
    blip(ctx, out, at, 0.22, 880, 880, 0.16)
    blip(ctx, out, at + 0.13, 0.3, 1318.5, 1318.5, 0.16)
    return 0.4
  },
  win: (ctx, out, at) => {
    several(9, 0.045, 0.02, at, (time) => chipClick(ctx, out, time))
    ;[523.25, 659.25, 783.99, 1046.5].forEach((note, i) =>
      blip(ctx, out, at + 0.12 + i * 0.09, 0.32, note, note, 0.2, 'triangle'),
    )
    return 0.8
  },
  pot: (ctx, out, at) => {
    several(6, 0.05, 0.02, at, (time) => chipClick(ctx, out, time, 0.16))
    return 0.35
  },
  tick: (ctx, out, at) => {
    blip(ctx, out, at, 0.04, 1250, 1100, 0.18, 'square')
    return 0.1
  },
}

/** Plays the cues one after another. Does nothing when sound is off or unavailable. */
export function playCues(cues: readonly SoundCue[]): void {
  if (cues.length === 0 || !soundEnabled()) {
    return
  }
  const engine = audio()
  if (engine === null) {
    return
  }
  let at = engine.ctx.currentTime + 0.02
  for (const cue of cues) {
    at += CUES[cue](engine.ctx, engine.out, at) + 0.04
  }
}

/**
 * Creates the audio context on the first click or key press, which is when browsers allow
 * it to make sound. Without this the first few cues of a session would be silent.
 */
export function installAudioUnlock(): void {
  const unlock = () => {
    audio()
    window.removeEventListener('pointerdown', unlock)
    window.removeEventListener('keydown', unlock)
  }
  window.addEventListener('pointerdown', unlock)
  window.addEventListener('keydown', unlock)
}

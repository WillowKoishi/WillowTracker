package willow.music.tracker.core.synth;

import willow.music.tracker.core.instrument.Fc14Patch;

/** Interprets FC14 frequency and volume sequences at the original 50 Hz clock. */
public final class Fc14VoiceState {
    public record PitchChange(long frame, int semitones, int periodSlide) { }
    public static final PitchChange[] NO_PITCH_CHANGES = new PitchChange[0];
    private static final int[] PERIODS = {
        3424,3232,3048,2880,2712,2560,2416,2280,2152,2032,1920,1812,
        1712,1616,1524,1440,1356,1280,1208,1140,1076,1016,960,907,
        856,808,762,720,678,640,604,570,538,508,480,453,
        428,404,381,360,339,320,302,285,269,254,240,226,
        214,202,190,180,170,160,151,143,135,127,120,113
    };
    private static final double AMIGA_CLOCK = 3546895.0; // PAL Paula clock in Hz.
    private static final int END = -1;
    private Fc14Patch.Bank bank;
    private Fc14Patch.Wave wave, pendingWave;
    private boolean pendingSwap;
    private int originalNote, baseNote, volumeBase, frequencyBase, frequencyPc, volumePc;
    private int rate, pitch, volume, volumeSpeed, volumeWait, frequencyWait;
    private int vibratoSpeed, vibratoDepth, vibratoDelay, vibratoValue, vibratoDirection;
    private int pitchBend, pitchBendStep, pitchBendLeft, volumeBendStep, volumeBendLeft;
    private int rowBend, rowBendStep;
    private long frame, nextTick;
    private long tick;
    private double pos, increment, tuning;
    private float outputVolume, volumeStep;
    private int volumeRamp;
    private PitchChange[] changes = NO_PITCH_CHANGES;
    private int nextChange;

    public void trigger(Fc14Patch patch, int midiNote, int octaveShift, float cents, int sampleRate) {
        bank = patch.bank();
        originalNote = baseNote = (midiNote + octaveShift * 12 - 36) & 127;
        tuning = Math.pow(2, cents / 1200.0);
        rate = sampleRate;
        volumeBase = patch.instrument() * Fc14Patch.SCRIPT_BYTES;
        frequencyBase = bank.volumeAt(volumeBase + 1, 0) * Fc14Patch.SCRIPT_BYTES;
        frequencyPc = frequencyBase;
        volumePc = volumeBase + 5;
        volumeSpeed = bank.volumeAt(volumeBase, 1);
        if (volumeSpeed == 0) volumeSpeed = 255;
        vibratoSpeed = bank.volumeAt(volumeBase + 2, 0);
        vibratoDepth = bank.volumeAt(volumeBase + 3, 0);
        vibratoDelay = bank.volumeAt(volumeBase + 4, 0);
        vibratoValue = vibratoDepth;
        vibratoDirection = -1;
        wave = bank.wave(bank.frequencyAt(frequencyBase + 1, 255));
        pendingWave = null;
        pendingSwap = false;
        pos = increment = 0;
        pitch = volume = frequencyWait = volumeWait = 0;
        pitchBend = pitchBendStep = pitchBendLeft = volumeBendStep = volumeBendLeft = 0;
        rowBend = rowBendStep = 0;
        outputVolume = volumeStep = 0;
        volumeRamp = 0;
        frame = nextTick = tick = nextChange = 0;
        changes = NO_PITCH_CHANGES;
    }

    public void pitchChanges(PitchChange[] points) { changes = points; }
    public float currentLevel() { return outputVolume; }

    public float nextSample() {
        prepareFrame();
        float sample = 0;
        if (wave != null && pos < wave.length()) {
            int index = (int) pos;
            float first = wave.sample(index);
            int next = index + 1;
            float second = next < wave.length() ? wave.sample(next)
                    : wave.loops() ? wave.sample(wave.loopStart()) : first;
            sample = first + (second - first) * (float) (pos - index);
        }
        advance(1);
        return sample * outputVolume;
    }

    public void advanceSilent(long frames) {
        while (frames > 0) {
            prepareFrame();
            long changeFrame = nextChange < changes.length ? changes[nextChange].frame() : Long.MAX_VALUE;
            long count = Math.min(frames, Math.min(nextTick, changeFrame) - frame);
            advance(count);
            frames -= count;
        }
    }

    private void prepareFrame() {
        boolean changed = false;
        while (nextChange < changes.length && frame >= changes[nextChange].frame()) {
            PitchChange command = changes[nextChange++];
            int note = (originalNote + command.semitones()) & 127;
            if (note != baseNote) rowBend = 0;
            baseNote = note;
            rowBendStep = command.periodSlide();
            changed = true;
        }
        if (frame >= nextTick) {
            executeFrequency();
            executeVolume();
            if (vibratoDelay > 0) {
                vibratoDelay--;
            } else if (vibratoDepth != 0) {
                vibratoValue += vibratoSpeed * vibratoDirection;
                if (vibratoValue < 0 || vibratoValue > vibratoDepth * 2) {
                    vibratoValue = clamp(vibratoValue, 0, vibratoDepth * 2);
                    vibratoDirection = -vibratoDirection;
                }
            }
            if ((tick & 1) == 0) {
                if (pitchBendLeft > 0) {
                    pitchBendLeft--;
                    pitchBend = clamp(pitchBend - pitchBendStep, -4096, 4096);
                }
                rowBend = clamp(rowBend - rowBendStep, -4096, 4096);
            }
            float target = volume / 64f;
            volumeRamp = Math.max(1, rate / 1000);
            volumeStep = (target - outputVolume) / volumeRamp;
            nextTick = (++tick * rate + 49) / 50;
            changed = true;
        }
        if (changed) {
            int note = (pitch >= 0 ? baseNote + pitch : pitch) & 127;
            int period = period(note) + pitchBend + rowBend;
            if (vibratoDelay == 0) {
                int shift = Math.max(0, (95 - note * 2) / 24 + 1);
                if (note >= 48) shift = 0;
                period += (vibratoValue - vibratoDepth) << shift;
            }
            // Use the player's 1/16 Hz PAL rate resolution to avoid phase drift on held notes.
            double frequency = Math.floor(AMIGA_CLOCK * 16 / clamp(period, 113, 3424)) / 16;
            increment = frequency * tuning / rate;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int period(int note) {
        if (note < 48) return PERIODS[note + 12];
        if (note < 60 || note >= 120) return PERIODS[59];
        return PERIODS[note - 60];
    }

    private void advance(long frames) {
        frame += frames;
        int ramp = (int) Math.min(frames, volumeRamp);
        outputVolume += volumeStep * ramp;
        volumeRamp -= ramp;
        if (volumeRamp == 0) outputVolume = volume / 64f;
        if (wave == null || pos >= wave.length()) return;
        double distance = increment * frames;
        if (pendingSwap && pos + distance >= wave.length()) {
            distance -= wave.length() - pos;
            wave = pendingWave;
            pendingSwap = false;
            pos = wave != null && wave.loops() ? wave.loopStart() : 0;
        }
        if (wave == null) return;
        pos += distance;
        if (wave.loops() && pos >= wave.length()) {
            pos = wave.loopStart() + (pos - wave.loopStart()) % wave.loopLength();
        }
    }

    private void executeFrequency() {
        if (frequencyPc == END || frequencyWait-- > 0) return;
        // Malformed scripts can jump forever without consuming a tick.
        for (int budget = 0; budget < 32; budget++) {
            int command = bank.frequencyAt(frequencyPc++, 0xE1);
            switch (command) {
                case 0xE0 -> {
                    frequencyPc = frequencyBase + (bank.frequencyAt(frequencyPc, 0) & 63);
                    int target = bank.frequencyAt(frequencyPc, 0);
                    if (target == 0xE0 || target == 0xE1) { setPitch(); return; }
                }
                case 0xE1 -> { frequencyPc = END; return; }
                case 0xE2, 0xE4 -> {
                    Fc14Patch.Wave next = bank.wave(bank.frequencyAt(frequencyPc++, 255));
                    if (command == 0xE4 && wave != null && pos < wave.length()) {
                        pendingWave = next;
                        pendingSwap = true;
                    } else {
                        switchWave(next);
                    }
                    if (command == 0xE2) {
                        volumePc = volumeBase + 5;
                        volumeWait = 0;
                    }
                    setPitch();
                    return;
                }
                case 0xE3 -> {
                    vibratoSpeed = bank.frequencyAt(frequencyPc++, 0);
                    vibratoDepth = bank.frequencyAt(frequencyPc++, 0);
                    setPitch();
                    return;
                }
                case 0xE7 -> {
                    frequencyBase = bank.frequencyAt(frequencyPc, 0) * Fc14Patch.SCRIPT_BYTES;
                    frequencyPc = frequencyBase;
                }
                case 0xE8 -> {
                    int delay = bank.frequencyAt(frequencyPc++, 0);
                    if (delay > 0) { frequencyWait = delay - 1; return; }
                }
                case 0xE9 -> { frequencyPc = END; return; } // SSMP is excluded by the importer.
                case 0xEA -> {
                    pitchBendStep = (byte) bank.frequencyAt(frequencyPc++, 0);
                    pitchBendLeft = bank.frequencyAt(frequencyPc++, 0);
                    setPitch();
                    return;
                }
                default -> { pitch = (byte) command; return; }
            }
        }
    }

    private void switchWave(Fc14Patch.Wave next) {
        wave = next;
        pendingSwap = false;
        if (wave == null || pos >= wave.length()) pos = 0;
    }

    private void setPitch() { pitch = (byte) bank.frequencyAt(frequencyPc++, 0); }

    private void executeVolume() {
        if (volumeBendLeft > 0) {
            if ((tick & 1) == 0) {
                volumeBendLeft--;
                volume = clamp(volume + volumeBendStep, 0, 64);
            }
            return;
        }
        if (volumePc == END || volumeWait-- > 0) return;
        for (int budget = 0; budget < 32; budget++) {
            int command = bank.volumeAt(volumePc++, 0xE1);
            switch (command) {
                case 0xE0 -> {
                    int target = bank.volumeAt(volumePc, 0) & 63;
                    volumePc = volumeBase + (target < 5 ? target + 256 : target);
                }
                case 0xE1 -> { volumePc = END; return; }
                case 0xE8 -> {
                    int delay = bank.volumeAt(volumePc++, 0);
                    if (delay != 0 || volumeSpeed > 1) {
                        volumeWait = Math.max(0, delay + volumeSpeed - 2);
                        return;
                    }
                }
                case 0xEA -> {
                    volumeBendStep = (byte) bank.volumeAt(volumePc++, 0);
                    volumeBendLeft = Math.max(0, bank.volumeAt(volumePc++, 0) - 1);
                    volume = clamp(volume + volumeBendStep, 0, 64);
                    return;
                }
                default -> {
                    volume = Math.min(command & 127, 64);
                    volumeWait = volumeSpeed - 1;
                    return;
                }
            }
        }
    }
}

package willow.music.tracker.core.voice;

import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.VoiceMode;

/**
 * Fixed-capacity pre-allocated voice pool supporting multi-track polyphony,
 * mono/legato/portamento, choke groups, noteId-targeted note-off, and priority voice stealing.
 */
public final class VoicePool {

    private final Voice[] voices;
    private final int maxVoices;
    private final int sampleRate;
    private final long masterSeed;
    private long nextAgeOrder = 1L;

    public VoicePool(int maxVoices, int sampleRate, long masterSeed) {
        this.maxVoices = maxVoices;
        this.sampleRate = sampleRate;
        this.masterSeed = masterSeed;
        this.voices = new Voice[maxVoices];
        for (int i = 0; i < maxVoices; i++) {
            this.voices[i] = new Voice();
        }
    }

    public void reset() {
        for (int i = 0; i < maxVoices; i++) {
            voices[i].reset();
        }
        nextAgeOrder = 1L;
    }

    public Voice noteOn(
            int trackIndex,
            int busIndex,
            InstrumentDef instrument,
            int trackPolyphonyLimit,
            int noteId,
            int midiNote,
            float velocity,
            long eventOrdinal) {

        // 1. Choke group enforcement: choke all active voices in the same non-zero choke group.
        int chokeGroup = instrument.chokeGroup();
        if (chokeGroup > 0) {
            for (int i = 0; i < maxVoices; i++) {
                Voice v = voices[i];
                if (v.isActive() && v.chokeGroup() == chokeGroup) {
                    v.choke(sampleRate);
                }
            }
        }

        // 2. MONO / LEGATO track handling: reuse active voice on this track if present.
        VoiceMode mode = instrument.voiceMode();
        if (mode == VoiceMode.MONO || mode == VoiceMode.LEGATO) {
            Voice existing = findLatestActiveOnTrack(trackIndex);
            if (existing != null) {
                boolean retrigger = (mode == VoiceMode.MONO);
                existing.retargetMono(
                        instrument, noteId, midiNote, velocity, nextAgeOrder++, sampleRate, retrigger);
                return existing;
            }
        }

        // 3. Per-track polyphony cap enforcement.
        int trackActive = countActiveOnTrack(trackIndex);
        Voice slot;
        boolean stolen;
        if (trackActive >= trackPolyphonyLimit) {
            slot = selectVictimOnTrack(trackIndex);
            stolen = true;
        } else {
            slot = findFreeVoice();
            if (slot != null) {
                stolen = false;
            } else {
                slot = selectGlobalVictim();
                stolen = true;
            }
        }

        long voiceSeed = masterSeed
                ^ (eventOrdinal * 0x9E3779B97F4A7C15L)
                ^ ((long) trackIndex << 32)
                ^ ((long) midiNote << 16);

        slot.triggerNew(
                trackIndex, busIndex, instrument, noteId, midiNote, velocity,
                nextAgeOrder++, voiceSeed, sampleRate, stolen);
        return slot;
    }

    public void noteOff(int trackIndex, int noteId, int midiNote) {
        if (noteId > 0) {
            for (int i = 0; i < maxVoices; i++) {
                Voice v = voices[i];
                if (v.isActive() && v.trackIndex() == trackIndex && v.noteId() == noteId) {
                    v.release();
                }
            }
            return;
        }

        // Match oldest non-releasing active voice on (trackIndex, midiNote).
        Voice oldest = null;
        for (int i = 0; i < maxVoices; i++) {
            Voice v = voices[i];
            if (v.isActive()
                    && !v.isReleasingOrChoking()
                    && v.trackIndex() == trackIndex
                    && v.midiNote() == midiNote) {
                if (oldest == null || v.ageOrder() < oldest.ageOrder()) {
                    oldest = v;
                }
            }
        }
        if (oldest != null) {
            oldest.release();
        }
    }

    public int activeCount() {
        int count = 0;
        for (int i = 0; i < maxVoices; i++) {
            if (voices[i].isActive()) {
                count++;
            }
        }
        return count;
    }

    public int capacity() {
        return maxVoices;
    }

    public Voice voiceAt(int index) {
        return voices[index];
    }

    private Voice findFreeVoice() {
        for (int i = 0; i < maxVoices; i++) {
            if (!voices[i].isActive()) {
                return voices[i];
            }
        }
        return null;
    }

    private Voice findLatestActiveOnTrack(int trackIndex) {
        Voice latest = null;
        for (int i = 0; i < maxVoices; i++) {
            Voice v = voices[i];
            if (v.isActive() && v.trackIndex() == trackIndex) {
                if (latest == null || v.ageOrder() > latest.ageOrder()) {
                    latest = v;
                }
            }
        }
        return latest;
    }

    private int countActiveOnTrack(int trackIndex) {
        int count = 0;
        for (int i = 0; i < maxVoices; i++) {
            Voice v = voices[i];
            if (v.isActive() && v.trackIndex() == trackIndex) {
                count++;
            }
        }
        return count;
    }

    private Voice selectVictimOnTrack(int trackIndex) {
        Voice victim = null;
        for (int i = 0; i < maxVoices; i++) {
            Voice v = voices[i];
            if (v.isActive() && v.trackIndex() == trackIndex) {
                if (isBetterVictim(v, victim)) {
                    victim = v;
                }
            }
        }
        return victim != null ? victim : voices[0];
    }

    private Voice selectGlobalVictim() {
        Voice victim = null;
        for (int i = 0; i < maxVoices; i++) {
            Voice v = voices[i];
            if (isBetterVictim(v, victim)) {
                victim = v;
            }
        }
        return victim != null ? victim : voices[0];
    }

    /**
     * Stealing priority:
     * 1. Releasing/choking voices before active sustained voices;
     * 2. Lower current envelope energy;
     * 3. Older voice (lower ageOrder).
     */
    private static boolean isBetterVictim(Voice candidate, Voice currentBest) {
        if (currentBest == null) {
            return true;
        }
        boolean candRel = candidate.isReleasingOrChoking();
        boolean bestRel = currentBest.isReleasingOrChoking();
        if (candRel != bestRel) {
            return candRel;
        }
        float candEnergy = candidate.currentEnergy();
        float bestEnergy = currentBest.currentEnergy();
        if (Math.abs(candEnergy - bestEnergy) > 1.0e-5f) {
            return candEnergy < bestEnergy;
        }
        return candidate.ageOrder() < currentBest.ageOrder();
    }
}

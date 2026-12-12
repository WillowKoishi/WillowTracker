package willow.music.tracker.codec;

import willow.music.tracker.core.automation.AutomationCurve;
import willow.music.tracker.core.dsp.EffectSpec;
import willow.music.tracker.core.instrument.AdsrParams;
import willow.music.tracker.core.instrument.FilterDef;
import willow.music.tracker.core.instrument.FilterMode;
import willow.music.tracker.core.instrument.FmOperatorDef;
import willow.music.tracker.core.instrument.FmPatchDef;
import willow.music.tracker.core.instrument.InstrumentDef;
import willow.music.tracker.core.instrument.LfoParams;
import willow.music.tracker.core.instrument.MultiStageEnvelopeParams;
import willow.music.tracker.core.instrument.SamplerPatchDef;
import willow.music.tracker.core.instrument.SubtractivePatchDef;
import willow.music.tracker.core.instrument.VoiceMode;
import willow.music.tracker.core.instrument.Waveform;
import willow.music.tracker.core.sequencer.ArrangementEntry;
import willow.music.tracker.core.sequencer.BusDef;
import willow.music.tracker.core.sequencer.ModuleData;
import willow.music.tracker.core.sequencer.NoteEvent;
import willow.music.tracker.core.sequencer.Pattern;
import willow.music.tracker.core.sequencer.TempoMap;
import willow.music.tracker.core.sequencer.TrackDef;
import willow.music.tracker.model.ModuleMetadata;
import willow.music.tracker.model.ParameterTarget;
import willow.music.tracker.model.ProceduralAssetSpec;
import willow.music.tracker.model.RenderIntent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Human-readable, diff-friendly, zero-dependency text authoring codec (.wtk.txt)
 * supporting metadata, render intent, declarative procedural assets, stable IDs, and automation.
 */
public final class TextModuleCodec {

    private TextModuleCodec() {
    }

    public static String encode(ModuleData m) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("# WillowTracker Text Module v2\n");
        sb.append("TITLE ").append(escape(m.title())).append('\n');
        if (!m.metadata().isEmpty()) {
            ModuleMetadata meta = m.metadata();
            sb.append("META ")
                    .append(escape(meta.author())).append(' ')
                    .append(escape(meta.license())).append(' ')
                    .append(escape(meta.projectId())).append(' ')
                    .append(escape(meta.generatorVersion())).append('\n');
        }
        if (!m.renderIntent().isDefault()) {
            RenderIntent ri = m.renderIntent();
            sb.append(String.format(Locale.ROOT, "RENDER_INTENT %d %.6f %.6f %.6f %.6f %d %d%n",
                    ri.masterSeed(), ri.masterHeadroomGain(), ri.masterLimiterCeiling(),
                    ri.limiterAttackMs(), ri.limiterReleaseMs(), ri.referenceSampleRate(), ri.requiredVoices()));
        }
        sb.append("PPQ ").append(m.ppq()).append('\n');
        sb.append("LENGTH ").append(m.lengthTicks()).append('\n');
        if (m.loopEnabled()) {
            sb.append("LOOP ").append(m.loopStartTick()).append(' ').append(m.loopEndTick()).append('\n');
            if (m.resetOnLoop()) sb.append("LOOP_RESET true\n");
        }
        for (TempoMap.TempoChange tc : m.tempoMap().changes()) {
            sb.append(String.format(Locale.ROOT, "TEMPO %d %.6f%n", tc.tick(), tc.bpm()));
        }
        for (ProceduralAssetSpec asset : m.proceduralAssets().values()) {
            sb.append(String.format(Locale.ROOT, "PROC_ASSET %s %s %d %d %.6f %d",
                    escape(asset.id()), escape(asset.generator()), asset.generatorVersion(),
                    asset.seed(), asset.durationMs(), asset.rootMidiNote()));
            for (Map.Entry<String, Double> p : asset.parameters().entrySet()) {
                sb.append(' ').append(escape(p.getKey())).append('=').append(Double.toString(p.getValue()));
            }
            sb.append('\n');
        }
        for (BusDef bus : m.buses()) {
            bus.requireSerializableEffects();
            sb.append(String.format(Locale.ROOT, "BUS %d %s %.6f%n",
                    bus.index(), escape(bus.name()), bus.initialGain()));
            if (!bus.id().equals(bus.name())) {
                sb.append("BUS_ID ").append(bus.index()).append(' ').append(escape(bus.id())).append('\n');
            }
            for (EffectSpec effect : bus.effectSpecs()) {
                sb.append("BUS_FX ").append(bus.index()).append(' ').append(effect).append('\n');
            }
        }
        for (InstrumentDef inst : m.instruments().values()) {
            encodeInstrument(sb, inst);
        }
        for (TrackDef t : m.tracks()) {
            sb.append(String.format(Locale.ROOT, "TRACK %d %s %s %s %.6f %.6f %d%n",
                    t.index(), escape(t.name()), escape(t.busName()), escape(t.instrumentId()),
                    t.gain(), t.pan(), t.polyphonyLimit()));
            if (!t.id().equals("track_" + t.index())) {
                sb.append("TRACK_ID ").append(t.index()).append(' ').append(escape(t.id())).append('\n');
            }
        }
        for (Pattern pat : m.patterns().values()) {
            sb.append("PATTERN ").append(escape(pat.id())).append(' ').append(pat.lengthTicks()).append('\n');
            for (NoteEvent ev : pat.events()) {
                if (!ev.pitchChanges().isEmpty()) throw new UnsupportedOperationException("Use .wtk for FC14 pitch commands");
                sb.append(String.format(Locale.ROOT, "  EV %d %s %d %d %.6f %d",
                        ev.tickOffset(), ev.type().name(), ev.noteId(), ev.midiNote(), ev.velocity(), ev.microtimingFrames()));
                if (ev.instrumentId() != null) sb.append(' ').append(escape(ev.instrumentId()));
                sb.append('\n');
            }
            sb.append("END_PATTERN\n");
        }
        for (ArrangementEntry e : m.arrangement()) {
            sb.append(String.format(Locale.ROOT, "ARRG %d %s %d %d%n",
                    e.trackIndex(), escape(e.patternId()), e.startTick(), e.repeatCount()));
        }
        for (AutomationCurve lane : m.automations()) {
            if (lane.hasStableTarget()) {
                sb.append("AUTO_TARGET ").append(escape(lane.stableTarget().canonicalKey())).append('\n');
            } else {
                sb.append("AUTO ").append(lane.targetType().name()).append(' ').append(lane.targetIndex()).append('\n');
            }
            for (AutomationCurve.Point pt : lane.points()) {
                sb.append(String.format(Locale.ROOT, "  PT %d %.6f %s%n",
                        pt.tick(), pt.value(), pt.interpolation().name()));
            }
            sb.append("END_AUTO\n");
        }
        return sb.toString();
    }

    public static ModuleData decode(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Text module input is empty");
        }
        String[] lines = text.split("\\R");
        String title = "Untitled";
        ModuleMetadata metadata = ModuleMetadata.EMPTY;
        RenderIntent renderIntent = RenderIntent.DEFAULT;
        int ppq = 960;
        long lengthTicks = 0L;
        boolean loop = false;
        boolean resetOnLoop = false;
        long loopStart = 0L;
        long loopEnd = 0L;

        List<TempoMap.TempoChange> tempos = new ArrayList<>();
        List<BusDef> buses = new ArrayList<>();
        Map<Integer, String> busIds = new LinkedHashMap<>();
        Map<Integer, List<EffectSpec>> busEffects = new LinkedHashMap<>();
        List<ProceduralAssetSpec> procAssets = new ArrayList<>();
        List<InstrumentDef> instruments = new ArrayList<>();
        List<TrackDef> tracks = new ArrayList<>();
        Map<Integer, String> trackIds = new LinkedHashMap<>();
        List<Pattern> patterns = new ArrayList<>();
        List<ArrangementEntry> arrg = new ArrayList<>();
        List<AutomationCurve> autos = new ArrayList<>();

        Pattern.Builder curPat = null;
        AutomationCurve.Builder curAuto = null;
        InstrumentDef.Builder curInst = null;
        FmPatchDef.Builder curFm = null;
        SubtractivePatchDef.Builder curSub = null;

        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] tok = line.split("\\s+");
            String cmd = tok[0];
            switch (cmd) {
                case "TITLE" -> title = unescape(tok[1]);
                case "META" -> metadata = new ModuleMetadata(
                        tok.length > 1 ? unescape(tok[1]) : "",
                        tok.length > 2 ? unescape(tok[2]) : "",
                        tok.length > 3 ? unescape(tok[3]) : "",
                        tok.length > 4 ? unescape(tok[4]) : "WillowTracker-1.0");
                case "RENDER_INTENT" -> renderIntent = new RenderIntent(
                        Long.parseLong(tok[1]), Float.parseFloat(tok[2]), Float.parseFloat(tok[3]),
                        Float.parseFloat(tok[4]), Float.parseFloat(tok[5]),
                        Integer.parseInt(tok[6]), Integer.parseInt(tok[7]));
                case "PPQ" -> ppq = Integer.parseInt(tok[1]);
                case "LENGTH" -> lengthTicks = Long.parseLong(tok[1]);
                case "LOOP" -> {
                    loop = true;
                    loopStart = Long.parseLong(tok[1]);
                    loopEnd = Long.parseLong(tok[2]);
                }
                case "LOOP_RESET" -> resetOnLoop = Boolean.parseBoolean(tok[1]);
                case "TEMPO" -> tempos.add(new TempoMap.TempoChange(Long.parseLong(tok[1]), Double.parseDouble(tok[2])));
                case "PROC_ASSET" -> {
                    String id = unescape(tok[1]);
                    String gen = unescape(tok[2]);
                    int ver = Integer.parseInt(tok[3]);
                    long seed = Long.parseLong(tok[4]);
                    double durMs = Double.parseDouble(tok[5]);
                    int root = Integer.parseInt(tok[6]);
                    Map<String, Double> params = new LinkedHashMap<>();
                    for (int i = 7; i < tok.length; i++) {
                        int eq = tok[i].indexOf('=');
                        if (eq <= 0 || eq >= tok[i].length() - 1) {
                            throw new IllegalArgumentException("Malformed PROC_ASSET parameter: " + tok[i]);
                        }
                        params.put(unescape(tok[i].substring(0, eq)), Double.parseDouble(tok[i].substring(eq + 1)));
                    }
                    procAssets.add(new ProceduralAssetSpec(id, gen, ver, seed, durMs, root, params));
                }
                case "BUS" -> buses.add(BusDef.of(Integer.parseInt(tok[1]), unescape(tok[2]), Float.parseFloat(tok[3])));
                case "BUS_ID" -> busIds.put(Integer.parseInt(tok[1]), unescape(tok[2]));
                case "BUS_FX" -> {
                    int index = Integer.parseInt(tok[1]);
                    List<EffectSpec> effects = busEffects.computeIfAbsent(index, k -> new ArrayList<>());
                    if (effects.size() >= 32) throw new IllegalArgumentException("Too many bus effects");
                    effects.add(EffectSpec.parse(String.join(" ", java.util.Arrays.copyOfRange(tok, 2, tok.length))));
                }
                case "TRACK" -> tracks.add(new TrackDef(
                        Integer.parseInt(tok[1]), unescape(tok[2]), unescape(tok[3]), unescape(tok[4]),
                        Float.parseFloat(tok[5]), Float.parseFloat(tok[6]), Integer.parseInt(tok[7])));
                case "TRACK_ID" -> trackIds.put(Integer.parseInt(tok[1]), unescape(tok[2]));
                case "INST_BASIC" -> {
                    InstrumentDef.Builder ib = InstrumentDef.builder(unescape(tok[1]))
                            .name(unescape(tok[2]))
                            .waveform(Waveform.valueOf(tok[3]))
                            .pulseDuty(Float.parseFloat(tok[4]))
                            .gain(Float.parseFloat(tok[5]))
                            .detuneCents(Float.parseFloat(tok[6]))
                            .octaveShift(Integer.parseInt(tok[7]))
                            .voiceMode(VoiceMode.valueOf(tok[8]))
                            .portamentoMs(Float.parseFloat(tok[9]))
                            .chokeGroup(Integer.parseInt(tok[10]))
                            .ampEnvelope(AdsrParams.of(
                                    Float.parseFloat(tok[11]), Float.parseFloat(tok[12]),
                                    Float.parseFloat(tok[13]), Float.parseFloat(tok[14])));
                    instruments.add(ib.build());
                }
                case "INST_SAMPLER_PROC" -> {
                    String id = unescape(tok[1]);
                    String name = unescape(tok[2]);
                    String assetId = unescape(tok[3]);
                    float gain = Float.parseFloat(tok[4]);
                    float detune = Float.parseFloat(tok[5]);
                    int oct = Integer.parseInt(tok[6]);
                    VoiceMode vm = VoiceMode.valueOf(tok[7]);
                    float porta = Float.parseFloat(tok[8]);
                    int choke = Integer.parseInt(tok[9]);
                    boolean ignorePitch = Boolean.parseBoolean(tok[10]);
                    AdsrParams amp = AdsrParams.of(
                            Float.parseFloat(tok[11]), Float.parseFloat(tok[12]),
                            Float.parseFloat(tok[13]), Float.parseFloat(tok[14]));
                    FilterDef filter = tok.length > 15
                            ? FilterDef.of(FilterMode.valueOf(tok[15]), Float.parseFloat(tok[16]), Float.parseFloat(tok[17]))
                            : FilterDef.NONE;
                    instruments.add(InstrumentDef.builder(id)
                            .name(name)
                            .samplerPatch(new SamplerPatchDef(null, assetId, amp, filter, ignorePitch))
                            .gain(gain).detuneCents(detune).octaveShift(oct)
                            .voiceMode(vm).portamentoMs(porta).chokeGroup(choke)
                            .build());
                }
                case "INST_FM" -> {
                    curInst = InstrumentDef.builder(unescape(tok[1]))
                            .name(unescape(tok[2]))
                            .gain(Float.parseFloat(tok[3]))
                            .detuneCents(Float.parseFloat(tok[4]))
                            .octaveShift(Integer.parseInt(tok[5]))
                            .voiceMode(VoiceMode.valueOf(tok[6]))
                            .portamentoMs(Float.parseFloat(tok[7]))
                            .chokeGroup(Integer.parseInt(tok[8]));
                    curFm = FmPatchDef.builder()
                            .algorithmHint(Integer.parseInt(tok[9]))
                            .breathNoiseGain(Float.parseFloat(tok[10]))
                            .vibrato(new LfoParams(
                                    Float.parseFloat(tok[11]), Float.parseFloat(tok[12]),
                                    Float.parseFloat(tok[13]), Float.parseFloat(tok[14])));
                }
                case "FM_OP" -> {
                    int idx = Integer.parseInt(tok[1]);
                    boolean fixed = Boolean.parseBoolean(tok[2]);
                    double freqVal = Double.parseDouble(tok[3]);
                    FmOperatorDef.Builder ob = FmOperatorDef.builder().enabled(true);
                    if (fixed) ob.fixedHz(freqVal); else ob.ratio(freqVal);
                    ob.detuneCents(Float.parseFloat(tok[4]))
                            .outputLevel(Float.parseFloat(tok[5]))
                            .velocitySensitivity(Float.parseFloat(tok[6]))
                            .keyRateScaling(Float.parseFloat(tok[7]))
                            .keyLevelScaling(Integer.parseInt(tok[8]), Float.parseFloat(tok[9]), Float.parseFloat(tok[10]))
                            .feedbackIndexRad(Float.parseFloat(tok[11]));
                    float initL = Float.parseFloat(tok[12]);
                    float[] ts = {Float.parseFloat(tok[13]), Float.parseFloat(tok[15]), Float.parseFloat(tok[17]), Float.parseFloat(tok[19])};
                    float[] ls = {Float.parseFloat(tok[14]), Float.parseFloat(tok[16]), Float.parseFloat(tok[18]), Float.parseFloat(tok[20])};
                    int mask = Integer.parseInt(tok[21]);
                    boolean[] exps = {(mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0, (mask & 8) != 0};
                    ob.envelope(new MultiStageEnvelopeParams(initL, ts, ls, exps));
                    curFm.operator(idx, ob.build());
                    curFm.carrier(idx, Float.parseFloat(tok[22]));
                }
                case "FM_EDGE" -> curFm.connect(Integer.parseInt(tok[1]), Integer.parseInt(tok[2]), Float.parseFloat(tok[3]));
                case "FM_FB" -> curFm.delayedFeedback(Integer.parseInt(tok[1]), Integer.parseInt(tok[2]), Float.parseFloat(tok[3]));
                case "END_INST_FM" -> {
                    instruments.add(curInst.fmPatch(curFm.build()).build());
                    curInst = null;
                    curFm = null;
                }
                case "INST_SUB" -> {
                    curInst = InstrumentDef.builder(unescape(tok[1]))
                            .name(unescape(tok[2]))
                            .gain(Float.parseFloat(tok[3]))
                            .detuneCents(Float.parseFloat(tok[4]))
                            .octaveShift(Integer.parseInt(tok[5]))
                            .voiceMode(VoiceMode.valueOf(tok[6]))
                            .portamentoMs(Float.parseFloat(tok[7]))
                            .chokeGroup(Integer.parseInt(tok[8]));
                    curSub = SubtractivePatchDef.builder()
                            .drive(Float.parseFloat(tok[9]))
                            .ampEnvelope(AdsrParams.of(
                                    Float.parseFloat(tok[10]), Float.parseFloat(tok[11]),
                                    Float.parseFloat(tok[12]), Float.parseFloat(tok[13])))
                            .filter(FilterDef.of(
                                    FilterMode.valueOf(tok[14]), Float.parseFloat(tok[15]), Float.parseFloat(tok[16]),
                                    AdsrParams.of(Float.parseFloat(tok[17]), Float.parseFloat(tok[18]),
                                            Float.parseFloat(tok[19]), Float.parseFloat(tok[20])),
                                    Float.parseFloat(tok[21]), Float.parseFloat(tok[22])))
                            .vibrato(new LfoParams(
                                    Float.parseFloat(tok[23]), Float.parseFloat(tok[24]),
                                    Float.parseFloat(tok[25]), Float.parseFloat(tok[26])));
                }
                case "SUB_OSC" -> curSub.osc(Integer.parseInt(tok[1]), SubtractivePatchDef.OscSlot.of(
                        Waveform.valueOf(tok[2]), Float.parseFloat(tok[3]), Float.parseFloat(tok[4]),
                        Integer.parseInt(tok[5]), Float.parseFloat(tok[6])));
                case "END_INST_SUB" -> {
                    instruments.add(curInst.subtractivePatch(curSub.build()).build());
                    curInst = null;
                    curSub = null;
                }
                case "PATTERN" -> curPat = Pattern.builder(unescape(tok[1]), Long.parseLong(tok[2]));
                case "EV" -> curPat.addEvent(new NoteEvent(
                        Long.parseLong(tok[1]), NoteEvent.Type.valueOf(tok[2]),
                        Integer.parseInt(tok[3]), Integer.parseInt(tok[4]),
                        Float.parseFloat(tok[5]), Integer.parseInt(tok[6]), tok.length > 7 ? unescape(tok[7]) : null));
                case "END_PATTERN" -> {
                    patterns.add(curPat.build());
                    curPat = null;
                }
                case "ARRG" -> arrg.add(new ArrangementEntry(
                        Integer.parseInt(tok[1]), unescape(tok[2]), Long.parseLong(tok[3]), Integer.parseInt(tok[4])));
                case "AUTO" -> {
                    AutomationCurve.TargetType tt = AutomationCurve.TargetType.valueOf(tok[1]);
                    int idx = Integer.parseInt(tok[2]);
                    curAuto = switch (tt) {
                        case TRACK_FILTER_CUTOFF_HZ -> AutomationCurve.trackFilterCutoff(idx);
                        case TRACK_GAIN -> AutomationCurve.trackGain(idx);
                        case TRACK_PAN -> AutomationCurve.trackPan(idx);
                        case BUS_GAIN -> AutomationCurve.busGain(idx);
                        case BUS_WIDTH -> AutomationCurve.busWidth(idx);
                        case EFFECT_WET -> throw new IllegalArgumentException("Use AUTO_TARGET for EFFECT_WET");
                    };
                }
                case "AUTO_TARGET" -> curAuto = AutomationCurve.forTarget(ParameterTarget.parseCanonical(unescape(tok[1])));
                case "PT" -> curAuto.point(Long.parseLong(tok[1]), Float.parseFloat(tok[2]),
                        AutomationCurve.Interpolation.valueOf(tok[3]));
                case "END_AUTO" -> {
                    autos.add(curAuto.build());
                    curAuto = null;
                }
                default -> throw new IllegalArgumentException("Unknown directive in text module: " + cmd);
            }
        }

        ModuleData.Builder mb = ModuleData.builder(title)
                .metadata(metadata)
                .renderIntent(renderIntent)
                .ppq(ppq)
                .tempoMap(tempos.isEmpty() ? TempoMap.constant(120.0) : TempoMap.of(tempos))
                .lengthTicks(lengthTicks);
        if (loop) mb.loop(loopStart, loopEnd);
        mb.resetOnLoop(resetOnLoop);
        for (ProceduralAssetSpec asset : procAssets) mb.addProceduralAsset(asset);
        for (int index : busEffects.keySet()) {
            if (index < 0 || index >= buses.size()) throw new IllegalArgumentException("Invalid effect bus index");
        }
        for (BusDef b : buses) {
            String busId = busIds.getOrDefault(b.index(), b.id());
            mb.addBus(BusDef.withIdAndEffects(busId, b.index(), b.name(), b.initialGain(),
                    busEffects.getOrDefault(b.index(), List.of())));
        }
        for (InstrumentDef i : instruments) mb.addInstrument(i);
        for (TrackDef t : tracks) {
            String trackId = trackIds.getOrDefault(t.index(), t.id());
            mb.addTrack(TrackDef.withId(trackId, t.index(), t.name(), t.busName(), t.instrumentId(),
                    t.gain(), t.pan(), t.polyphonyLimit()));
        }
        for (Pattern p : patterns) mb.addPattern(p);
        for (ArrangementEntry a : arrg) mb.addArrangement(a);
        for (AutomationCurve c : autos) mb.addAutomation(c);
        return mb.build();
    }

    private static void encodeInstrument(StringBuilder sb, InstrumentDef inst) {
        switch (inst.synthType()) {
            case BASIC -> {
                AdsrParams a = inst.ampEnvelope();
                sb.append(String.format(Locale.ROOT,
                        "INST_BASIC %s %s %s %.6f %.6f %.6f %d %s %.6f %d %.6f %.6f %.6f %.6f%n",
                        escape(inst.id()), escape(inst.name()), inst.waveform().name(), inst.pulseDuty(),
                        inst.gain(), inst.detuneCents(), inst.octaveShift(), inst.voiceMode().name(),
                        inst.portamentoMs(), inst.chokeGroup(),
                        a.attackMs(), a.decayMs(), a.sustainLevel(), a.releaseMs()));
            }
            case FM -> {
                FmPatchDef fm = inst.fmPatch();
                LfoParams v = fm.vibrato();
                sb.append(String.format(Locale.ROOT,
                        "INST_FM %s %s %.6f %.6f %d %s %.6f %d %d %.6f %.6f %.6f %.6f %.6f%n",
                        escape(inst.id()), escape(inst.name()), inst.gain(), inst.detuneCents(), inst.octaveShift(),
                        inst.voiceMode().name(), inst.portamentoMs(), inst.chokeGroup(),
                        fm.algorithmHint(), fm.breathNoiseGain(),
                        v.rateHz(), v.depthCents(), v.delayMs(), v.fadeInMs()));
                for (int i = 0; i < FmPatchDef.MAX_OPERATORS; i++) {
                    FmOperatorDef op = fm.operator(i);
                    if (!op.enabled()) continue;
                    MultiStageEnvelopeParams e = op.envelope();
                    int mask = (e.isExponential(0) ? 1 : 0) | (e.isExponential(1) ? 2 : 0)
                            | (e.isExponential(2) ? 4 : 0) | (e.isExponential(3) ? 8 : 0);
                    sb.append(String.format(Locale.ROOT,
                            "  FM_OP %d %b %.6f %.6f %.6f %.6f %.6f %d %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %d %.6f%n",
                            i, op.fixedFrequency(), op.fixedFrequency() ? op.fixedFrequencyHz() : op.frequencyRatio(),
                            op.detuneCents(), op.outputLevel(), op.velocitySensitivity(), op.keyRateScaling(),
                            op.keyLevelBreakMidi(), op.keyLevelLeftDbPerOct(), op.keyLevelRightDbPerOct(),
                            op.feedbackIndexRad(), e.initialLevel(),
                            e.timeMs(0), e.level(0), e.timeMs(1), e.level(1),
                            e.timeMs(2), e.level(2), e.timeMs(3), e.level(3), mask, fm.carrierGain(i)));
                }
                for (int s = 0; s < 6; s++) {
                    for (int d = 0; d < 6; d++) {
                        float depth = fm.modDepthRad(s, d);
                        if (depth > 0.0f) {
                            sb.append(String.format(Locale.ROOT, "  FM_EDGE %d %d %.6f%n", s, d, depth));
                        }
                    }
                }
                if (fm.feedbackSrcOp() >= 0 && fm.delayedFeedbackRad() > 0.0f) {
                    sb.append(String.format(Locale.ROOT, "  FM_FB %d %d %.6f%n",
                            fm.feedbackSrcOp(), fm.feedbackDstOp(), fm.delayedFeedbackRad()));
                }
                sb.append("END_INST_FM\n");
            }
            case SUBTRACTIVE -> {
                SubtractivePatchDef sub = inst.subtractivePatch();
                AdsrParams a = sub.ampEnvelope();
                FilterDef f = sub.filter();
                AdsrParams fe = f.envelope();
                LfoParams v = sub.vibrato();
                sb.append(String.format(Locale.ROOT,
                        "INST_SUB %s %s %.6f %.6f %d %s %.6f %d %.6f %.6f %.6f %.6f %.6f %s %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f %.6f%n",
                        escape(inst.id()), escape(inst.name()), inst.gain(), inst.detuneCents(), inst.octaveShift(),
                        inst.voiceMode().name(), inst.portamentoMs(), inst.chokeGroup(), sub.drive(),
                        a.attackMs(), a.decayMs(), a.sustainLevel(), a.releaseMs(),
                        f.mode().name(), f.cutoffHz(), f.resonanceQ(),
                        fe.attackMs(), fe.decayMs(), fe.sustainLevel(), fe.releaseMs(),
                        f.envAmountOctaves(), f.keyTracking(),
                        v.rateHz(), v.depthCents(), v.delayMs(), v.fadeInMs()));
                for (int i = 0; i < SubtractivePatchDef.MAX_OSCILLATORS; i++) {
                    SubtractivePatchDef.OscSlot osc = sub.oscillator(i);
                    if (osc.enabled()) {
                        sb.append(String.format(Locale.ROOT, "  SUB_OSC %d %s %.6f %.6f %d %.6f%n",
                                i, osc.waveform().name(), osc.gain(), osc.pulseDuty(), osc.octaveShift(), osc.detuneCents()));
                    }
                }
                sb.append("END_INST_SUB\n");
            }
            case SAMPLER -> {
                SamplerPatchDef sp = inst.samplerPatch();
                if (!sp.isProcedural()) {
                    throw new UnsupportedOperationException(
                            "TextModuleCodec does not inline raw binary PCM samples; use procedural assets or BinaryModuleCodec (.wtk)");
                }
                AdsrParams a = sp.ampEnvelope();
                FilterDef f = sp.filter();
                sb.append(String.format(Locale.ROOT,
                        "INST_SAMPLER_PROC %s %s %s %.6f %.6f %d %s %.6f %d %b %.6f %.6f %.6f %.6f %s %.6f %.6f%n",
                        escape(inst.id()), escape(inst.name()), escape(sp.proceduralAssetId()),
                        inst.gain(), inst.detuneCents(), inst.octaveShift(),
                        inst.voiceMode().name(), inst.portamentoMs(), inst.chokeGroup(), sp.ignorePitch(),
                        a.attackMs(), a.decayMs(), a.sustainLevel(), a.releaseMs(),
                        f.mode().name(), f.cutoffHz(), f.resonanceQ()));
            }
            case FC14 -> throw new UnsupportedOperationException("Use .wtk for FC14 instruments");
        }
    }

    private static String escape(String s) {
        return s.replace("%", "%25").replace(" ", "%20").replace("\n", "%0A").replace("\r", "%0D");
    }

    private static String unescape(String s) {
        return s.replace("%0D", "\r").replace("%0A", "\n").replace("%20", " ").replace("%25", "%");
    }
}

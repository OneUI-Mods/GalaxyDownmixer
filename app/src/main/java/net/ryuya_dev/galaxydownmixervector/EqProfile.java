package net.ryuya_dev.galaxydownmixervector;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Equalizer APO text subset used by the app and the PCM process. */
record EqProfile(List<Band> common, List<Band> left, List<Band> right,
                 double commonGain, double leftGain, double rightGain) {
    static final EqProfile FLAT = new EqProfile(List.of(), List.of(), List.of(), 0, 0, 0);
    private static final int MAX_BANDS = 24;
    private static final String NUMBER = "([-+]?[0-9]+(?:\\.[0-9]+)?)";
    private static final Pattern FILTER = Pattern.compile(
            "Filter(?:\\s+\\d+)?\\s*:\\s*ON\\s+PK\\s+Fc\\s+" + NUMBER +
            "\\s+Hz\\s+Gain\\s+" + NUMBER + "\\s+dB\\s+Q\\s+" + NUMBER, Pattern.CASE_INSENSITIVE);
    private static final Pattern PREAMP = Pattern.compile("Preamp\\s*:\\s*" + NUMBER + "\\s+dB", Pattern.CASE_INSENSITIVE);
    private static final Pattern OFF = Pattern.compile("Filter(?:\\s+\\d+)?\\s*:\\s*OFF(?:\\s+.*)?", Pattern.CASE_INSENSITIVE);

    EqProfile {
        common = List.copyOf(common);
        left = List.copyOf(left);
        right = List.copyOf(right);
    }

    record Band(double frequency, double gain, double q) { }

    static EqProfile parse(String text) {
        if (text.length() > 32768) throw new IllegalArgumentException("0");
        var common = new ArrayList<Band>();
        var left = new ArrayList<Band>();
        var right = new ArrayList<Band>();
        var current = common;
        double commonGain = 0, leftGain = 0, rightGain = 0;
        int number = 0;
        for (String raw : text.split("\\R")) {
            number++;
            String line = raw.split("#", 2)[0].replace("\uFEFF", "").strip();
            if (line.isEmpty() || OFF.matcher(line).matches()) continue;
            if (line.regionMatches(true, 0, "Channel:", 0, 8)) {
                current = switch (line.substring(8).strip().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT)) {
                    case "ALL", "L R", "R L" -> common;
                    case "L" -> left;
                    case "R" -> right;
                    default -> throw new IllegalArgumentException(Integer.toString(number));
                };
                continue;
            }
            var preamp = PREAMP.matcher(line);
            if (preamp.matches()) {
                double gain = value(preamp.group(1), -36, 18, number);
                if (current == common) commonGain = gain;
                else if (current == left) leftGain = gain;
                else rightGain = gain;
                continue;
            }
            var filter = FILTER.matcher(line);
            if (!filter.matches() || current.size() == MAX_BANDS) throw new IllegalArgumentException(Integer.toString(number));
            current.add(new Band(value(filter.group(1), 10, 48_000, number),
                    value(filter.group(2), -36, 18, number), value(filter.group(3), 0.05, 32, number)));
        }
        return new EqProfile(common, left, right, commonGain, leftGain, rightGain);
    }

    private static double value(String text, double min, double max, int line) {
        double number = Double.parseDouble(text);
        if (!Double.isFinite(number) || number < min || number > max) throw new IllegalArgumentException(Integer.toString(line));
        return number;
    }
}

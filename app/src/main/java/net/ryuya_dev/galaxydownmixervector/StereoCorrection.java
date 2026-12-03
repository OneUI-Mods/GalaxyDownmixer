package net.ryuya_dev.galaxydownmixervector;

/** Common RBJ peaking EQ, channel swap, then correction for each physical ear. */
final class StereoCorrection {
    private final Bank commonLeft, commonRight, physicalLeft, physicalRight;
    private final boolean swap;
    double left, right;

    StereoCorrection(EqProfile profile, int sampleRate, boolean swap) {
        this.swap = swap;
        commonLeft = new Bank(profile.common(), profile.commonGain(), sampleRate);
        commonRight = new Bank(profile.common(), profile.commonGain(), sampleRate);
        physicalLeft = new Bank(profile.left(), profile.leftGain(), sampleRate);
        physicalRight = new Bank(profile.right(), profile.rightGain(), sampleRate);
    }

    void process(double inLeft, double inRight) {
        double l = commonLeft.process(inLeft);
        double r = commonRight.process(inRight);
        left = physicalLeft.process(swap ? r : l);
        right = physicalRight.process(swap ? l : r);
    }

    void reset() {
        commonLeft.reset();
        commonRight.reset();
        physicalLeft.reset();
        physicalRight.reset();
    }

    private static final class Bank {
        final Peak[] filters;
        final double gain;

        Bank(java.util.List<EqProfile.Band> bands, double db, int rate) {
            filters = bands.stream().filter(b -> b.gain() != 0 && b.frequency() < rate / 2.0)
                    .map(b -> new Peak(b, rate)).toArray(Peak[]::new);
            gain = Math.pow(10, db / 20);
        }

        double process(double value) {
            for (Peak filter : filters) value = filter.process(value);
            return value * gain;
        }

        void reset() { for (Peak filter : filters) filter.z1 = filter.z2 = 0; }
    }

    private static final class Peak {
        final double b0, b1, b2, a1, a2;
        double z1, z2;

        Peak(EqProfile.Band band, int rate) {
            double a = Math.pow(10, band.gain() / 40);
            double w = 2 * Math.PI * band.frequency() / rate;
            double alpha = Math.sin(w) / (2 * band.q());
            double norm = 1 + alpha / a;
            b0 = (1 + alpha * a) / norm;
            b1 = a1 = -2 * Math.cos(w) / norm;
            b2 = (1 - alpha * a) / norm;
            a2 = (1 - alpha / a) / norm;
        }

        double process(double sample) {
            double out = b0 * sample + z1;
            z1 = b1 * sample - a1 * out + z2;
            z2 = b2 * sample - a2 * out;
            return out;
        }
    }
}

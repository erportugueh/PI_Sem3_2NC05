package pt.ipp.isep.dei.shoprobot.planning.fsiap.usfa03;

public class BrakingAndDetectionCalculator {

    public static final double GRAVITY_M_S2 = 9.81;
    public static final double REACTION_TIME_S = 0.3;
    public static final double MAX_MOTOR_BRAKING_FORCE_N = 60.0;
    public static final double STANDARD_ROBOT_MASS_KG = 35.0;
    public static final double REFRIGERATED_ROBOT_MASS_KG = 45.0;
    public static final double MAX_LOAD_KG = 30.0;

    public static final double LIDAR_WAVELENGTH_M = 905e-9; // 905 nm
    public static final double SPEED_OF_LIGHT_M_S = 3.0e8;
    public static final double PLANCK_CONSTANT_J_S = 6.62607015e-34;
    public static final double AIR_REFRACTIVE_INDEX = 1.0;
    public static final double GLASS_REFRACTIVE_INDEX = 1.5;

    public record BrakingMetrics(
            double motorLimitDecelMps2,
            double gripLimitDecelMps2,
            double effectiveDecelMps2,
            boolean limitedByMotor,
            double reactionDistanceM,
            double brakingDistanceM,
            double stoppingDistanceM,
            double stoppingTimeS
    ) {}

    public record OpticalGlassReflection(
            double reflectedFractionR0,
            double transmittedFractionT0
    ) {}

    public double decelerationMps2(double robotMassKg, double loadMassKg, SurfaceCondition surface) {
        validatePositive(robotMassKg, "robotMassKg");
        validateLoad(loadMassKg);
        double totalMassKg = robotMassKg + loadMassKg;
        double motorLimit = MAX_MOTOR_BRAKING_FORCE_N / totalMassKg;
        double gripLimit = surface.getStaticFrictionCoeff() * GRAVITY_M_S2;
        return Math.min(motorLimit, gripLimit);
    }

    public BrakingMetrics computeBrakingMetrics(double robotMassKg, double loadMassKg,
                                               double speedMps, SurfaceCondition surface) {
        validateNonNegative(speedMps, "speedMps");
        double totalMassKg = robotMassKg + loadMassKg;
        double motorLimit = MAX_MOTOR_BRAKING_FORCE_N / totalMassKg;
        double gripLimit = surface.getStaticFrictionCoeff() * GRAVITY_M_S2;
        double decel = Math.min(motorLimit, gripLimit);

        double reactionDist = speedMps * REACTION_TIME_S;
        double brakingDist = (speedMps * speedMps) / (2.0 * decel);
        double stoppingDist = reactionDist + brakingDist;
        double stoppingTime = REACTION_TIME_S + (speedMps / decel);

        return new BrakingMetrics(
                motorLimit,
                gripLimit,
                decel,
                motorLimit <= gripLimit,
                reactionDist,
                brakingDist,
                stoppingDist,
                stoppingTime
        );
    }

    public boolean willLoadSlide(double decelerationMps2, double boxStaticFrictionCoeff) {
        validateNonNegative(decelerationMps2, "decelerationMps2");
        validateNonNegative(boxStaticFrictionCoeff, "boxStaticFrictionCoeff");
        double maxNoSlipDecel = boxStaticFrictionCoeff * GRAVITY_M_S2;
        return decelerationMps2 > maxNoSlipDecel;
    }

    public double photonFrequencyHz(double wavelengthM) {
        validatePositive(wavelengthM, "wavelengthM");
        return SPEED_OF_LIGHT_M_S / wavelengthM;
    }

    public double photonEnergyJ(double wavelengthM) {
        validatePositive(wavelengthM, "wavelengthM");
        return (PLANCK_CONSTANT_J_S * SPEED_OF_LIGHT_M_S) / wavelengthM;
    }

    public double timeOfFlightDistanceM(double roundTripTimeS) {
        validateNonNegative(roundTripTimeS, "roundTripTimeS");
        return (SPEED_OF_LIGHT_M_S * roundTripTimeS) / 2.0;
    }

    public double requiredTimeResolutionS(double distanceResolutionM) {
        validatePositive(distanceResolutionM, "distanceResolutionM");
        return (2.0 * distanceResolutionM) / SPEED_OF_LIGHT_M_S;
    }

    public double snellRefractedAngleRad(double n1, double theta1Rad, double n2) {
        validatePositive(n1, "n1");
        validatePositive(n2, "n2");
        double sinTheta2 = (n1 / n2) * Math.sin(theta1Rad);
        if (Math.abs(sinTheta2) > 1.0) {
            throw new IllegalArgumentException("Total internal reflection occurs for given angle and indices.");
        }
        return Math.asin(sinTheta2);
    }

    public OpticalGlassReflection normalGlassReflection(double n1, double n2) {
        validatePositive(n1, "n1");
        validatePositive(n2, "n2");
        double ratio = (n1 - n2) / (n1 + n2);
        double r0 = ratio * ratio;
        double t0 = 1.0 - r0;
        return new OpticalGlassReflection(r0, t0);
    }

    /**
     * Placa de vidro com duas interfaces (ar-vidro e vidro-ar), sem absorção e somando as
     * reflexões múltiplas incoerentes: R = 2 R0 / (1 + R0), T = 1 - R.
     */
    public OpticalGlassReflection glassPaneReflection(double n1, double n2) {
        double r0 = normalGlassReflection(n1, n2).reflectedFractionR0();
        double r = 2.0 * r0 / (1.0 + r0);
        return new OpticalGlassReflection(r, 1.0 - r);
    }

    public double maxSafeSpeedMps(double robotMassKg, double loadMassKg, SurfaceCondition surface,
                                  double detectionRangeM, double safetyMarginM) {
        validateNonNegative(detectionRangeM, "detectionRangeM");
        validateNonNegative(safetyMarginM, "safetyMarginM");
        double availableDistM = detectionRangeM - safetyMarginM;
        if (availableDistM <= 0.0) {
            return 0.0;
        }
        double a = decelerationMps2(robotMassKg, loadMassKg, surface);
        // d_stop(v) = v * t_r + v^2 / (2a) = availableDistM
        // (1/(2a)) v^2 + t_r v - availableDistM = 0
        double coeffA = 1.0 / (2.0 * a);
        double coeffB = REACTION_TIME_S;
        double coeffC = -availableDistM;
        double discriminant = coeffB * coeffB - 4.0 * coeffA * coeffC;
        return (-coeffB + Math.sqrt(discriminant)) / (2.0 * coeffA);
    }

    private void validateLoad(double loadMassKg) {
        if (loadMassKg < 0.0 || loadMassKg > MAX_LOAD_KG) {
            throw new IllegalArgumentException("Load must be between 0 and " + MAX_LOAD_KG + " kg.");
        }
    }

    private void validatePositive(double value, String name) {
        if (value <= 0.0) {
            throw new IllegalArgumentException(name + " must be positive.");
        }
    }

    private void validateNonNegative(double value, String name) {
        if (value < 0.0) {
            throw new IllegalArgumentException(name + " cannot be negative.");
        }
    }
}
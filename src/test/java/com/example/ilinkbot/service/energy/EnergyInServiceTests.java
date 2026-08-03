package com.example.ilinkbot.service.energy;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.model.energy.ActivityLevel;
import com.example.ilinkbot.model.energy.BiologicalSex;
import com.example.ilinkbot.model.energy.EnergyGoal;
import com.example.ilinkbot.model.energy.EnergyInRequest;
import com.example.ilinkbot.model.energy.EnergyInResult;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class EnergyInServiceTests {

    private final EnergyInService service = new EnergyInService(new HealthEnergyCalculator());

    @Test
    void calculatesAdultFatLossPlanWithMifflinStJeor() {
        EnergyInResult result = service.calculate(request(BiologicalSex.MALE, "25", "175", "70",
                ActivityLevel.LIGHTLY_ACTIVE, EnergyGoal.FAT_LOSS));

        assertThat(result.success()).isTrue();
        assertThat(result.formula()).isEqualTo("MIFFLIN_ST_JEOR");
        assertThat(result.bmrKcal()).isEqualByComparingTo("1674");
        assertThat(result.maintenanceKcal()).isEqualByComparingTo("2302");
        assertThat(result.goalAdjustmentKcal()).isEqualByComparingTo("-460");
        assertThat(result.targetIntakeKcal()).isEqualByComparingTo("1842");
    }

    @Test
    void rejectsMinorInsteadOfApplyingAnAdultFormula() {
        EnergyInResult result = service.calculate(request(BiologicalSex.FEMALE, "12", "150", "42",
                ActivityLevel.MODERATELY_ACTIVE, EnergyGoal.FAT_LOSS));

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo("UNSUPPORTED_AGE_GROUP");
        assertThat(result.formula()).isNull();
    }

    @Test
    void returnsEveryMissingFieldAtOnceAndClampsTargetToBmr() {
        EnergyInResult missing = service.calculate(new EnergyInRequest(null, null, null, null, null, null));
        assertThat(missing.errorCode()).isEqualTo("MISSING_REQUIRED_FIELDS");
        assertThat(missing.missingFields()).containsExactly(
                "sex", "ageYears", "heightCm", "weightKg", "activityLevel", "goal");

        EnergyInResult clamped = service.calculate(request(BiologicalSex.FEMALE, "30", "145", "30",
                ActivityLevel.SEDENTARY, EnergyGoal.FAT_LOSS));
        assertThat(clamped.success()).isTrue();
        assertThat(clamped.targetIntakeKcal()).isEqualByComparingTo(clamped.bmrKcal());
        assertThat(clamped.warnings()).hasSizeGreaterThan(1);
    }

    private EnergyInRequest request(BiologicalSex sex, String age, String height, String weight,
            ActivityLevel activityLevel, EnergyGoal goal) {
        return new EnergyInRequest(sex, new BigDecimal(age), new BigDecimal(height), new BigDecimal(weight),
                activityLevel, goal);
    }
}

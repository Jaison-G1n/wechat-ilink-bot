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

    private final EnergyInService service = new EnergyInService();

    @Test
    void calculatesAdultFatLossPlanWithMifflinStJeor() {
        EnergyInResult result = service.calculate(request(BiologicalSex.MALE, "25", "175", "70",
                ActivityLevel.LIGHTLY_ACTIVE, EnergyGoal.FAT_LOSS));

        assertThat(result.success()).isTrue();
        assertThat(result.formula()).isEqualTo("MIFFLIN_ST_JEOR");
        assertThat(result.bmrKcal()).isEqualByComparingTo("1674");
        assertThat(result.maintenanceKcal()).isEqualByComparingTo("2302");
        assertThat(result.goalAdjustmentKcal()).isEqualByComparingTo("-500");
        assertThat(result.targetIntakeKcal()).isEqualByComparingTo("1802");
    }

    @Test
    void returnsMinorMaintenanceWithSchofieldWithoutAdultAdjustment() {
        EnergyInResult result = service.calculate(request(BiologicalSex.FEMALE, "12", "150", "42",
                ActivityLevel.MODERATELY_ACTIVE, EnergyGoal.FAT_LOSS));

        assertThat(result.success()).isTrue();
        assertThat(result.formula()).isEqualTo("SCHOFIELD");
        assertThat(result.goalAdjustmentKcal()).isEqualByComparingTo("0");
        assertThat(result.targetIntakeKcal()).isEqualByComparingTo(result.maintenanceKcal());
        assertThat(result.warnings()).anyMatch(warning -> warning.contains("未成年人"));
    }

    @Test
    void returnsEveryMissingFieldAtOnceAndRejectsUnsafeAdultPlan() {
        EnergyInResult missing = service.calculate(new EnergyInRequest(null, null, null, null, null, null));
        assertThat(missing.errorCode()).isEqualTo("MISSING_REQUIRED_FIELDS");
        assertThat(missing.missingFields()).containsExactly("sex", "ageYears", "heightCm", "weightKg", "activityLevel", "goal");

        EnergyInResult unsafe = service.calculate(request(BiologicalSex.FEMALE, "30", "145", "30",
                ActivityLevel.SEDENTARY, EnergyGoal.FAT_LOSS));
        assertThat(unsafe.errorCode()).isEqualTo("UNSAFE_TARGET_INTAKE");
    }

    /** 使用字符串构建精确的测试输入。 */
    private EnergyInRequest request(BiologicalSex sex, String age, String height, String weight,
            ActivityLevel activityLevel, EnergyGoal goal) {
        return new EnergyInRequest(sex, new BigDecimal(age), new BigDecimal(height), new BigDecimal(weight), activityLevel, goal);
    }
}

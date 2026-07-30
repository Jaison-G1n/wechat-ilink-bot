package com.example.ilinkbot.service.content;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.PublishDraftRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.PublishDraftRepository;
import com.example.ilinkbot.model.content.enums.DraftStatus;
import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.content.dto.DailyContentResult;
import com.example.ilinkbot.service.nutrition.NutritionService;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class ContentValidationService {

    private static final double MAX_KCAL_PER_MEAL = 1200;
    private static final double MIN_KCAL_PER_MEAL = 200;
    private static final int MAX_TITLE_LENGTH = 30;
    private static final int MAX_BODY_LENGTH = 1000;
    private static final int MAX_TAGS = 10;

    private final DailyContentPlanRepository dailyContentPlanRepository;
    private final PublishDraftRepository publishDraftRepository;
    private final NutritionService nutritionService;

    public List<ValidationItem> validateDailyContent(long dailyContentPlanId) {
        DailyContentPlanRecord plan = dailyContentPlanRepository.findById(dailyContentPlanId)
                .orElse(null);
        if (plan == null) {
            return List.of(new ValidationItem("PLAN_NOT_FOUND", "daily content plan not found", false));
        }
        List<ValidationItem> items = new ArrayList<>();
        checkTitle(plan.contentTitle(), items);
        checkBody(plan.contentBody(), items);
        checkTags(plan.topicTagsJson(), items);
        checkCoverCopy(plan.coverCopy(), items);
        checkImagePrompts(plan.imagePromptJson(), items);
        checkIngredients(plan.ingredientsJson(), items);
        checkDishSteps(plan.dishStepsJson(), items);
        checkNutrition(plan.nutritionDataJson(), items);
        checkWorkoutContent(plan.workoutContent(), items);
        checkVideoScript(plan.videoScript(), items);
        checkVoiceScript(plan.voiceScript(), items);
        checkStoryboard(plan.storyboardJson(), items);
        checkSuggestedPublishTime(plan.suggestedPublishTime(), items);
        checkRiskWarnings(plan.riskWarnings(), items);
        return items;
    }

    public List<ValidationItem> validateDraft(long draftId) {
        PublishDraftRecord draft = publishDraftRepository.findById(draftId).orElse(null);
        if (draft == null) {
            return List.of(new ValidationItem("DRAFT_NOT_FOUND", "publish draft not found", false));
        }
        List<ValidationItem> items = new ArrayList<>();
        checkTitle(draft.title(), items);
        checkBody(draft.body(), items);
        checkTags(draft.topicTagsJson(), items);
        checkCoverCopy(draft.coverCopy(), items);
        checkRiskWarnings(draft.riskWarnings(), items);
        if (draft.dailyContentPlanId() != null) {
            DailyContentPlanRecord source = dailyContentPlanRepository.findById(draft.dailyContentPlanId()).orElse(null);
            if (source != null) {
                checkImagePrompts(source.imagePromptJson(), items);
                checkIngredients(source.ingredientsJson(), items);
                checkDishSteps(source.dishStepsJson(), items);
                checkNutrition(source.nutritionDataJson(), items);
                checkWorkoutContent(source.workoutContent(), items);
                checkVideoScript(source.videoScript(), items);
                checkVoiceScript(source.voiceScript(), items);
                checkStoryboard(source.storyboardJson(), items);
                checkSuggestedPublishTime(source.suggestedPublishTime(), items);
            }
        }
        return items;
    }

    public ValidationResult validateDraftStatusTransition(DraftStatus current, DraftStatus target) {
        if (current == target) {
            return ValidationResult.pass();
        }
        String error = isValidTransition(current, target);
        if (error != null) {
            return ValidationResult.fail("INVALID_STATUS_TRANSITION", error);
        }
        return ValidationResult.pass();
    }

    public ValidationResult validateNutrition(NutritionRequest request) {
        if (request == null || request.ingredients() == null || request.ingredients().isEmpty()) {
            return ValidationResult.fail("NUTRITION_DATA_MISSING", "ingredients are required for nutrition validation");
        }
        NutritionResult result = nutritionService.calculate(request);
        if (!result.success()) {
            return ValidationResult.fail(result.errorCode(), result.errorMessage());
        }
        if (!result.calculationComplete()) {
            return ValidationResult.fail("NUTRITION_INCOMPLETE", "nutrition calculation is incomplete");
        }
        double calories = result.totalCalories().doubleValue();
        if (calories < MIN_KCAL_PER_MEAL) {
            return ValidationResult.fail("CALORIES_TOO_LOW", "total calories " + calories
                    + " below minimum " + MIN_KCAL_PER_MEAL);
        }
        if (calories > MAX_KCAL_PER_MEAL) {
            return ValidationResult.fail("CALORIES_TOO_HIGH", "total calories " + calories
                    + " exceeds maximum " + MAX_KCAL_PER_MEAL);
        }
        return ValidationResult.pass();
    }

    public boolean isTerminalStatus(DraftStatus status) {
        return status == DraftStatus.PUBLISHED
                || status == DraftStatus.CANCELLED
                || status == DraftStatus.EXPIRED;
    }

    private void checkTitle(String title, List<ValidationItem> items) {
        if (!StringUtils.hasText(title)) {
            items.add(new ValidationItem("TITLE_EMPTY", "title is empty", false));
        } else if (title.length() > MAX_TITLE_LENGTH) {
            items.add(new ValidationItem("TITLE_TOO_LONG", "title exceeds " + MAX_TITLE_LENGTH + " characters", false));
        }
    }

    private void checkBody(String body, List<ValidationItem> items) {
        if (!StringUtils.hasText(body)) {
            items.add(new ValidationItem("BODY_EMPTY", "body is empty", false));
        } else if (body.length() > MAX_BODY_LENGTH) {
            items.add(new ValidationItem("BODY_TOO_LONG", "body exceeds " + MAX_BODY_LENGTH + " characters", false));
        }
    }

    private void checkTags(String tagsJson, List<ValidationItem> items) {
        if (!StringUtils.hasText(tagsJson) || "[]".equals(tagsJson)) {
            items.add(new ValidationItem("TAGS_EMPTY", "topic tags are empty", true));
            return;
        }
        try {
            List<String> tags = com.alibaba.fastjson2.JSON.parseArray(tagsJson, String.class);
            if (tags.size() > MAX_TAGS) {
                items.add(new ValidationItem("TAGS_TOO_MANY", "more than " + MAX_TAGS + " tags", false));
            }
        } catch (Exception e) {
            items.add(new ValidationItem("TAGS_PARSE_FAILED", "failed to parse topic tags", false));
        }
    }

    private void checkNutrition(String nutritionJson, List<ValidationItem> items) {
        if (!StringUtils.hasText(nutritionJson) || "{}".equals(nutritionJson)) {
            items.add(new ValidationItem("NUTRITION_MISSING", "nutrition data is missing", true));
        }
    }

    private void checkCoverCopy(String coverCopy, List<ValidationItem> items) {
        if (!StringUtils.hasText(coverCopy)) {
            items.add(new ValidationItem("COVER_COPY_EMPTY", "cover copy is empty", false));
        }
    }

    private void checkImagePrompts(String imagePromptJson, List<ValidationItem> items) {
        if (!StringUtils.hasText(imagePromptJson) || "[]".equals(imagePromptJson)) {
            items.add(new ValidationItem("IMAGE_PROMPTS_EMPTY", "image prompts are empty", false));
        }
    }

    private void checkIngredients(String ingredientsJson, List<ValidationItem> items) {
        if (!StringUtils.hasText(ingredientsJson) || "[]".equals(ingredientsJson)) {
            items.add(new ValidationItem("INGREDIENTS_MISSING", "ingredients are empty", false));
        }
    }

    private void checkDishSteps(String dishStepsJson, List<ValidationItem> items) {
        if (!StringUtils.hasText(dishStepsJson) || "[]".equals(dishStepsJson)) {
            items.add(new ValidationItem("DISH_STEPS_MISSING", "dish steps are empty", false));
        }
    }

    private void checkWorkoutContent(String workoutContent, List<ValidationItem> items) {
        if (!StringUtils.hasText(workoutContent)) {
            items.add(new ValidationItem("WORKOUT_CONTENT_MISSING", "workout content is empty", true));
        }
    }

    private void checkVideoScript(String videoScript, List<ValidationItem> items) {
        if (!StringUtils.hasText(videoScript)) {
            items.add(new ValidationItem("VIDEO_SCRIPT_MISSING", "video script is empty", false));
        }
    }

    private void checkVoiceScript(String voiceScript, List<ValidationItem> items) {
        if (!StringUtils.hasText(voiceScript)) {
            items.add(new ValidationItem("VOICE_SCRIPT_MISSING", "voice script is empty", true));
        }
    }

    private void checkStoryboard(String storyboardJson, List<ValidationItem> items) {
        if (!StringUtils.hasText(storyboardJson) || "[]".equals(storyboardJson)) {
            items.add(new ValidationItem("STORYBOARD_MISSING", "storyboard is empty", false));
        }
    }

    private void checkSuggestedPublishTime(String suggestedPublishTime, List<ValidationItem> items) {
        if (!StringUtils.hasText(suggestedPublishTime)) {
            items.add(new ValidationItem("PUBLISH_TIME_MISSING", "suggested publish time is empty", true));
        }
    }

    private void checkRiskWarnings(String riskWarnings, List<ValidationItem> items) {
        if (StringUtils.hasText(riskWarnings) && !"无".equals(riskWarnings.trim())) {
            items.add(new ValidationItem("RISK_WARNING", "risk warning: " + riskWarnings, true));
        }
    }

    String isValidTransition(DraftStatus current, DraftStatus target) {
        return switch (current) {
            case GENERATING -> switch (target) {
                case VALIDATING -> null;
                case CANCELLED -> null;
                default -> "cannot transition from GENERATING to " + target;
            };
            case VALIDATING -> switch (target) {
                case WAITING_APPROVAL -> null;
                case VALIDATION_FAILED -> null;
                case CANCELLED -> null;
                default -> "cannot transition from VALIDATING to " + target;
            };
            case WAITING_APPROVAL -> switch (target) {
                case APPROVED -> null;
                case GENERATING -> null;
                case CANCELLED -> null;
                default -> "cannot transition from WAITING_APPROVAL to " + target;
            };
            case APPROVED -> switch (target) {
                case READY_TO_FILL -> null;
                case CANCELLED -> null;
                default -> "cannot transition from APPROVED to " + target;
            };
            case READY_TO_FILL -> switch (target) {
                case FILL_FAILED -> null;
                case WAITING_USER_PUBLISH -> null;
                case CANCELLED -> null;
                default -> "cannot transition from READY_TO_FILL to " + target;
            };
            case WAITING_USER_PUBLISH -> switch (target) {
                case PUBLISHED -> null;
                case PUBLISH_FAILED -> null;
                case CANCELLED -> null;
                default -> "cannot transition from WAITING_USER_PUBLISH to " + target;
            };
            case VALIDATION_FAILED, FILL_FAILED, PUBLISH_FAILED -> switch (target) {
                case GENERATING -> null;
                case CANCELLED -> null;
                default -> "cannot transition from " + current + " to " + target;
            };
            case PUBLISHED, CANCELLED, EXPIRED ->
                    "cannot transition from terminal status " + current;
        };
    }

    public record ValidationItem(String code, String message, boolean warning) {}
    public record ValidationResult(boolean success, String errorCode, String errorMessage) {
        static ValidationResult pass() {
            return new ValidationResult(true, null, null);
        }
        static ValidationResult fail(String code, String message) {
            return new ValidationResult(false, code, message);
        }
    }
}

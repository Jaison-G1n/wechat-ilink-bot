package com.example.ilinkbot.service.image;

import com.example.ilinkbot.model.image.ImagePayload;
import com.example.ilinkbot.model.image.VisionAnalysisResult;

public interface VisionService {

    VisionAnalysisResult analyzeImage(ImagePayload image, String prompt);
}

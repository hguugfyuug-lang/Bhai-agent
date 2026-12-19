package com.example.data.ai

enum class PilotStepStatus {
    PENDING,
    RUNNING,
    AWAITING_APPROVAL,
    DONE,
    SKIPPED,
    FAILED,
}

enum class PilotActionType {
    OPEN_APP,
    WEB_SEARCH,
    OPEN_URL,
    OPEN_MAPS,
    SET_ALARM,
    SET_TIMER,
    DRAFT_SMS,
    OPEN_SETTINGS,
    DIAL_NUMBER,
    TAP_TEXT,
    TYPE_TEXT,
    SCROLL_DOWN,
    SCROLL_UP,
    PRESS_BACK,
    PRESS_HOME,
    READ_SCREEN,
    SPEAK,
    WAIT,
}

data class PilotStep(
    val id: Int,
    val type: PilotActionType,
    val title: String,
    val target: String,
    val value: String = "",
    val requiresApproval: Boolean = false,
    val status: PilotStepStatus = PilotStepStatus.PENDING,
    val resultMessage: String = "",
)

data class PilotPlan(
    val summary: String,
    val spokenReply: String,
    val steps: List<PilotStep>,
)

data class ScreenAnnotation(
    val stepNumber: Int,
    val label: String,
    val instruction: String,
    val xPercent: Float,
    val yPercent: Float,
    val widthPercent: Float,
    val heightPercent: Float,
)

data class ScreenGuideResult(
    val summary: String,
    val spokenGuide: String,
    val annotations: List<ScreenAnnotation>,
)

package id.musenexus.domain.taskchain

import id.musenexus.domain.model.AgentId
import id.musenexus.domain.model.TaskChainTemplateId

data class TaskChainTemplateStep(
    val id: String,
    val stepOrder: Int,
    val agentId: AgentId,
    val instructionTemplate: String
) {
    init {
        require(id.isNotBlank()) { "TaskChainTemplateStep id must not be blank" }
        require(stepOrder >= 0) { "stepOrder must be >= 0" }
        require(instructionTemplate.isNotBlank()) { "instructionTemplate must not be blank" }
    }
}

data class TaskChainTemplate(
    val id: TaskChainTemplateId,
    val name: String,
    val description: String,
    val maxHandoffChars: Int = TaskChainConstants.DEFAULT_MAX_HANDOFF_CHARS,
    val steps: List<TaskChainTemplateStep>,
    val updatedAtEpochMs: Long
) {
    init {
        require(name.isNotBlank()) { "TaskChainTemplate name must not be blank" }
        require(maxHandoffChars >= 1) { "maxHandoffChars must be >= 1" }
        require(steps.size in 1..TaskChainConstants.MAX_MVP_CHAIN_STEPS) {
            "TaskChainTemplate steps must be within 1..${TaskChainConstants.MAX_MVP_CHAIN_STEPS}"
        }
        steps.forEachIndexed { index, step ->
            require(step.stepOrder == index) {
                "TaskChainTemplate stepOrder must be contiguous starting at 0"
            }
        }
        require(updatedAtEpochMs >= 0L) { "updatedAtEpochMs must be >= 0" }
    }
}

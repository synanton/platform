package org.synanton.synflux.experiment;

import java.util.Map;

/** Versioned evaluation report attached to an experiment run manifest. */
public record EvaluationReport(
        String planId,
        String evaluatorVersion,
        String metricDefinitionVersion,
        String status,
        Map<String, Object> metrics,
        Map<String, StageEvaluation> stages,
        String interpretation
) {
    public record StageEvaluation(String status, Map<String, Object> metrics, String reason) {
    }
}

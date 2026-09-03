package com.example.finqa.analysis;

/** Internal adapter seam for optional LLM routing; deterministic routing remains the fallback. */
@FunctionalInterface
interface AssistantIntentClassifier {

    AssistantRouteDecision classify(String prompt);
}

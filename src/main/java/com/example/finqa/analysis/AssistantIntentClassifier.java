package com.example.finqa.analysis;

@FunctionalInterface
public interface AssistantIntentClassifier {

    AssistantRouteDecision classify(String prompt);
}

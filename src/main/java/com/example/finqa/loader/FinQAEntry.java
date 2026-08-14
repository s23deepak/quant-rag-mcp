package com.example.finqa.loader;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Minimal POJO for a single FinQA record.
 *
 * <p>The FinQA dataset (Chen et al., 2021) ships JSON with the following shape:
 * <pre>
 * {
 *   "id": "CNCMQ001-001",
 *   "pre_text":  ["...lines before the table..."],
 *   "post_text": ["...lines after the table..."],
 *   "table":     [["col1","col2"], ["row1v1","row1v2"]],
 *   "qa": {
 *     "question":  "What is the operating margin for 2020?",
 *     "program":   "divide(subtract(...), ...)",
 *     "gold":      12.34
 *   }
 * }
 * </pre>
 *
 * <p>This POJO uses {@link JsonIgnoreProperties} so missing or extra keys do not
 * break deserialization across the different FinQA releases on HuggingFace / Kaggle.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class FinQAEntry {

    private String id;
    private List<String> preText = List.of();
    private List<String> postText = List.of();
    private List<List<String>> table = List.of();

    /** The question / program / answer triplet. */
    private Qa qa;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public List<String> getPreText() { return preText; }
    public void setPreText(List<String> preText) { this.preText = preText == null ? List.of() : preText; }

    public List<String> getPostText() { return postText; }
    public void setPostText(List<String> postText) { this.postText = postText == null ? List.of() : postText; }

    public List<List<String>> getTable() { return table; }
    public void setTable(List<List<String>> table) { this.table = table == null ? List.of() : table; }

    public Qa getQa() { return qa; }
    public void setQa(Qa qa) { this.qa = qa; }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Qa {
        private String question;
        private String program;
        private Object gold;

        public String getQuestion() { return question; }
        public void setQuestion(String question) { this.question = question; }

        public String getProgram() { return program; }
        public void setProgram(String program) { this.program = program; }

        public Object getGold() { return gold; }
        public void setGold(Object gold) { this.gold = gold; }
    }
}

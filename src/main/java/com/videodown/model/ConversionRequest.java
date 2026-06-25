package com.videodown.model;

import java.util.List;

public class ConversionRequest {
    private List<String> inputPaths;
    private String inputFormat;
    private String outputFormat;

    public List<String> getInputPaths() {
        return inputPaths;
    }

    public void setInputPaths(List<String> inputPaths) {
        this.inputPaths = inputPaths;
    }

    public String getInputFormat() {
        return inputFormat;
    }

    public void setInputFormat(String inputFormat) {
        this.inputFormat = inputFormat;
    }

    public String getOutputFormat() {
        return outputFormat;
    }

    public void setOutputFormat(String outputFormat) {
        this.outputFormat = outputFormat;
    }
}

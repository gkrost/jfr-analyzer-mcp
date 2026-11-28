package id.mahaat.jfranalyzer;

/**
 * Client-safe failure while opening a JFR file or repository.
 */
public class RecordingProblem extends Exception {

    public RecordingProblem(String message) {
        super(message);
    }

    public RecordingProblem(String message, Throwable cause) {
        super(message, cause);
    }
}

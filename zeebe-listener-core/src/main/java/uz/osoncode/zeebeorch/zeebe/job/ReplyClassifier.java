package uz.osoncode.zeebeorch.zeebe.job;

import io.camunda.client.api.command.ClientHttpException;
import io.camunda.client.api.command.ClientStatusException;
import uz.osoncode.zeebeorch.ledger.enums.SettleOutcome;

/** Turns client exceptions into outcomes. gRPC and REST report the same thing with different codes. */
final class ReplyClassifier {

    private ReplyClassifier() {
    }

    static SettleReply classify(RuntimeException failure) {
        return switch (failure) {
            case ClientStatusException grpc -> new SettleReply(fromGrpc(grpc), grpc.getMessage());
            case ClientHttpException http -> new SettleReply(fromHttp(http.code()), http.getMessage());
            // the client itself refused to build the command
            case IllegalArgumentException invalid -> new SettleReply(SettleOutcome.REJECTED, invalid.getMessage());
            default -> new SettleReply(SettleOutcome.UNAVAILABLE, failure.toString());
        };
    }

    private static SettleOutcome fromGrpc(ClientStatusException failure) {
        return switch (failure.getStatusCode()) {
            case NOT_FOUND -> SettleOutcome.JOB_GONE;
            case FAILED_PRECONDITION -> SettleOutcome.NOT_ACTIVATED;
            case INVALID_ARGUMENT -> SettleOutcome.REJECTED;
            // wrong credentials included: fixing them must not cost anyone their finished work
            default -> SettleOutcome.UNAVAILABLE;
        };
    }

    private static SettleOutcome fromHttp(int code) {
        return switch (code) {
            case 404 -> SettleOutcome.JOB_GONE;
            case 409 -> SettleOutcome.NOT_ACTIVATED;
            case 400 -> SettleOutcome.REJECTED;
            default -> SettleOutcome.UNAVAILABLE;
        };
    }
}

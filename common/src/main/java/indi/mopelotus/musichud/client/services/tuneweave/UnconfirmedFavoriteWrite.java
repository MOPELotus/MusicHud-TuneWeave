package indi.mopelotus.musichud.client.services.tuneweave;

import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

public final class UnconfirmedFavoriteWrite extends RuntimeException {
    UnconfirmedFavoriteWrite(TuneWeaveApiClient.TuneWeaveException cause) { super(cause); }

    public static boolean matches(Throwable failure) {
        while (failure instanceof CompletionException || failure instanceof ExecutionException)
            failure = failure.getCause();
        return failure instanceof UnconfirmedFavoriteWrite;
    }

    static boolean reportedBy(TuneWeaveApiClient.TuneWeaveException api) {
        var details = api.getDetails();
        if (!details.isJsonObject()) return false;
        var outcome = details.getAsJsonObject().get("write_outcome");
        return outcome != null && outcome.isJsonPrimitive() && outcome.getAsJsonPrimitive().isString()
                && "unconfirmed".equals(outcome.getAsString());
    }
}

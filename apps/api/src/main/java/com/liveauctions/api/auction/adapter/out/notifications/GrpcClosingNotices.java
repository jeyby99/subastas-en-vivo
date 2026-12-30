package com.liveauctions.api.auction.adapter.out.notifications;

import com.liveauctions.api.auction.application.port.out.ClosingNotices;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.notifications.v1.AuctionClosedReply;
import com.liveauctions.notifications.v1.AuctionClosedRequest;
import com.liveauctions.notifications.v1.NotificationsGrpc;
import com.liveauctions.notifications.v1.NotificationsGrpc.NotificationsStub;
import com.liveauctions.notifications.v1.Outcome;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

/**
 * Tells the notification service (apps/notifications) that an auction closed, over gRPC (GPW-157). The call
 * is asynchronous: gRPC sends it and waits for the answer in its own threads. There is no retry, because a
 * lost notice changes nothing in the auction.
 */
class GrpcClosingNotices implements ClosingNotices, DisposableBean {

    private static final long LIMIT_SECONDS = 1;
    private static final Logger log = LoggerFactory.getLogger(GrpcClosingNotices.class);

    private final ManagedChannel channel;
    private final NotificationsStub notifications;

    /** It connects on the first call, so the API starts without the service. */
    GrpcClosingNotices(String address) {
        // No TLS: only for the private network of Docker Compose. Change it before the service runs elsewhere.
        this.channel = Grpc.newChannelBuilder(address, InsecureChannelCredentials.create()).build();
        this.notifications = NotificationsGrpc.newStub(channel);
    }

    @Override
    public void auctionClosed(Auction closed) {
        notifications.withDeadlineAfter(LIMIT_SECONDS, TimeUnit.SECONDS)
                .auctionClosed(requestFor(closed), new WarnIfItFails(closed.id()));
    }

    /** Identifiers, title, outcome and price only: no name and no e-mail. */
    private static AuctionClosedRequest requestFor(Auction closed) {
        AuctionClosedRequest.Builder request = AuctionClosedRequest.newBuilder()
                .setAuctionId(closed.id().toString())
                .setTitle(closed.title())
                .setSellerId(closed.seller().id().toString());
        if (closed.winner() == null) {
            return request.setOutcome(Outcome.OUTCOME_WITHOUT_BIDS).build();
        }
        return request.setOutcome(Outcome.OUTCOME_WITH_WINNER)
                .setWinnerId(closed.winner().id().toString())
                .setFinalPrice(closed.currentPrice().toPlainString())
                .build();
    }

    /** Lets the calls on their way finish. */
    @Override
    public void destroy() throws InterruptedException {
        channel.shutdown().awaitTermination(LIMIT_SECONDS, TimeUnit.SECONDS);
    }

    private record WarnIfItFails(UUID auctionId) implements StreamObserver<AuctionClosedReply> {

        @Override
        public void onNext(AuctionClosedReply reply) {
            // The service writes the notices in its own log.
        }

        @Override
        public void onError(Throwable failure) {
            log.warn("No notice of the close of auction {}: the notification service answered {}", auctionId,
                    Status.fromThrowable(failure).getCode());
        }

        @Override
        public void onCompleted() {
            // Nothing to close.
        }
    }
}

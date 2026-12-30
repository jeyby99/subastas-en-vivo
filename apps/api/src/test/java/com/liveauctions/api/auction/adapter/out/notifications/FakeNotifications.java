package com.liveauctions.api.auction.adapter.out.notifications;

import com.liveauctions.notifications.v1.AuctionClosedReply;
import com.liveauctions.notifications.v1.AuctionClosedRequest;
import com.liveauctions.notifications.v1.NotificationsGrpc;
import io.grpc.Grpc;
import io.grpc.InsecureServerCredentials;
import io.grpc.Server;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The notification service on a free port of this computer. It keeps each call, and can leave them without answer. */
class FakeNotifications extends NotificationsGrpc.NotificationsImplBase implements AutoCloseable {

    final List<AuctionClosedRequest> calls = new CopyOnWriteArrayList<>();
    volatile boolean frozen;
    private final Server server;

    FakeNotifications() throws IOException {
        server = Grpc.newServerBuilderForPort(0, InsecureServerCredentials.create()).addService(this).build().start();
    }

    String address() {
        return "localhost:" + server.getPort();
    }

    @Override
    public void auctionClosed(AuctionClosedRequest request, StreamObserver<AuctionClosedReply> answer) {
        calls.add(request);
        if (!frozen) {
            answer.onNext(AuctionClosedReply.newBuilder().setNotices(2).build());
            answer.onCompleted();
        }
    }

    @Override
    public void close() {
        server.shutdownNow();
    }
}

/*
 * Copyright 2026 LuxLabs
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package org.atmosphere.cpr;

import org.testng.annotations.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;

/**
 * Deterministic probe of the F2e analysis (appendix), kept as a permanent test of the module.
 * <p>
 * The long-polling request n is resumed after a broadcast; while its thread is still inside
 * {@code asyncSupport.action(n)} (before the {@code finally} of {@code resume()} runs {@code unregister()}),
 * the client renews the GET: request n+1, same UUID, is suspended, added to the broadcaster and registered in the
 * factory, and becomes the current resource of the application (as Vaadin's AtmospherePushConnection does with
 * {@code connect(n+1)}). Then the old thread is released. The next message, broadcast to n+1 exactly as
 * AtmospherePushConnection.sendMessage does ({@code resource.getBroadcaster().broadcast(message, resource)}),
 * must be delivered to n+1.
 * <p>
 * The original probe used Vaadin's AtmospherePushConnection for the current-connection bookkeeping; here that role
 * is played by a plain reference, so the test depends only on this module.
 * <p>
 * Mode "overlap" is red on 2.2.13.vaadin1 (n+1 is removed from factory and broadcaster by the cleanup of n, the
 * message is accepted, the Future completes, nothing is written). Mode "control" releases the old thread before
 * n+1 is suspended and is green on both versions: the externally visible callback order is the same in both
 * modes, which is why the callbacks alone do not discriminate.
 */
public class StaleResumeDeliveryTest {

    static final class Gate extends SameUuidResources.NoOpAsyncSupport {
        final CountDownLatch reached = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch oldBroadcasted = new CountDownLatch(1);
        volatile AtmosphereResource old;
        final boolean overlap;

        Gate(boolean overlap) {
            this.overlap = overlap;
        }

        void pause() {
            reached.countDown();
            try {
                if (!release.await(3, TimeUnit.SECONDS)) throw new AssertionError("gate timeout");
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public void action(AtmosphereResource r) {
            if (r == old && r.isResumed() && overlap) pause();
        }
    }

    @SuppressWarnings("unchecked")
    private static Future<Object> send(AtomicReference<AtmosphereResource> current, String message) {
        AtmosphereResource r = current.get();
        return (Future<Object>) r.getBroadcaster().broadcast(message, r);
    }

    private void run(final boolean overlap) throws Exception {
        SameUuidResources env = new SameUuidResources();
        Broadcaster b = env.broadcaster("F2e-memory-probe");
        final Gate gate = new Gate(overlap);
        final AtomicInteger nextBroadcasts = new AtomicInteger();
        final CountDownLatch nextBroadcasted = new CountDownLatch(1);
        final StringBuilder order = new StringBuilder();
        AtomicReference<AtmosphereResource> current = new AtomicReference<AtmosphereResource>();
        try {
            AtmosphereResourceImpl old = env.resource(b, gate);
            gate.old = old;
            old.addEventListener(new AtmosphereResourceEventListenerAdapter() {
                @Override
                public void onResume(AtmosphereResourceEvent e) {
                    order.append("old onResume;");
                }

                @Override
                public void onBroadcast(AtmosphereResourceEvent e) {
                    if (!gate.overlap) gate.pause();
                    order.append("old onBroadcast;");
                    gate.oldBroadcasted.countDown();
                }
            });
            old.suspend(-1);
            current.set(old);
            Future<Object> first = send(current, "message-0");
            assertTrue(gate.reached.await(3, TimeUnit.SECONDS), "old resume did not reach gate");

            final AtmosphereResourceImpl next = env.resource(b, gate);
            next.addEventListener(new AtmosphereResourceEventListenerAdapter() {
                @Override
                public void onSuspend(AtmosphereResourceEvent e) {
                    order.append("next onSuspend;");
                }

                @Override
                public void onBroadcast(AtmosphereResourceEvent e) {
                    nextBroadcasts.incrementAndGet();
                    nextBroadcasted.countDown();
                }
            });
            next.suspend(-1);
            current.set(next);
            assertTrue(SameUuidResources.isMember(b, next), "next missing before release");
            assertSame(env.config.resourcesFactory().find(SameUuidResources.UUID), next, "next not registered");

            gate.release.countDown();
            assertTrue(gate.oldBroadcasted.await(3, TimeUnit.SECONDS), "old broadcast did not finish");
            first.get(3, TimeUnit.SECONDS);
            assertEquals(order.toString(), "old onResume;next onSuspend;old onBroadcast;");

            assertTrue(next.isSuspended() && !next.isResumed() && !next.isCancelled(), "next state changed");
            assertFalse(SameUuidResources.isMember(b, old), "old request still member of the broadcaster");
            boolean registeredNext = env.config.resourcesFactory().find(SameUuidResources.UUID) == next;
            boolean memberNext = SameUuidResources.isMember(b, next);

            send(current, "message-1").get(3, TimeUnit.SECONDS);
            boolean delivered = nextBroadcasted.await(3, TimeUnit.SECONDS);
            String state = "after old returns: registeredNext=" + registeredNext + " memberNext=" + memberNext
                    + "; next onBroadcast count=" + nextBroadcasts.get();
            assertTrue(delivered, "next message not delivered although broadcast future completed; " + state);
            assertTrue(registeredNext && memberNext, state);
        } finally {
            gate.release.countDown();
            b.destroy();
            env.destroy();
        }
    }

    @Test
    public void overlap() throws Exception {
        run(true);
    }

    @Test
    public void control() throws Exception {
        run(false);
    }
}

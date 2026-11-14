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

import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

/**
 * Removing the resource of request n from a broadcaster removes only that object, never a member n+1 with the same
 * UUID; when n is the member it is still removed.
 */
public class BroadcasterIdentityTest {

    private SameUuidResources env;
    private Broadcaster b;
    private final AtomicInteger removedNotifications = new AtomicInteger();

    @BeforeMethod
    public void setUp() {
        env = new SameUuidResources();
        b = env.broadcaster("identity");
        removedNotifications.set(0);
        b.addBroadcasterListener(new BroadcasterListenerAdapter() {
            @Override
            public void onRemoveAtmosphereResource(Broadcaster broadcaster, AtmosphereResource r) {
                removedNotifications.incrementAndGet();
            }
        });
    }

    @AfterMethod
    public void tearDown() {
        b.destroy();
        env.destroy();
    }

    @Test
    public void staleRemoveKeepsEqualMember() {
        AtmosphereResourceImpl old = env.resource(b);
        AtmosphereResourceImpl next = env.resource(b);
        next.suspend(-1);
        assertTrue(SameUuidResources.isMember(b, next));

        b.removeAtmosphereResource(old);

        assertTrue(SameUuidResources.isMember(b, next), "broadcaster lost the current resource");
        assertEquals(b.getAtmosphereResources().size(), 1);
        assertEquals(removedNotifications.get(), 0, "a removal was notified for a resource that was not a member");
    }

    @Test
    public void staleRemoveAllKeepsEqualMemberInEveryBroadcaster() {
        Broadcaster other = env.broadcaster("identity-other");
        try {
            AtmosphereResourceImpl old = env.resource(b);
            AtmosphereResourceImpl next = env.resource(b);
            next.suspend(-1);
            other.addAtmosphereResource(next);

            env.broadcasterFactory.removeAllAtmosphereResource(old);

            assertTrue(SameUuidResources.isMember(b, next), "broadcaster lost the current resource");
            assertTrue(SameUuidResources.isMember(other, next), "other broadcaster lost the current resource");
        } finally {
            other.destroy();
        }
    }

    @Test
    public void removeOfMemberStillRemoves() {
        AtmosphereResourceImpl old = env.resource(b);
        old.suspend(-1);
        assertTrue(SameUuidResources.isMember(b, old));

        b.removeAtmosphereResource(old);

        assertFalse(SameUuidResources.isMember(b, old));
        assertTrue(b.getAtmosphereResources().isEmpty());
        assertEquals(removedNotifications.get(), 1);
    }

    @Test
    public void staleRemoveKeepsDeliveryToEqualMember() throws Exception {
        AtmosphereResourceImpl old = env.resource(b);
        final AtmosphereResourceImpl next = env.resource(b);
        final AtomicInteger delivered = new AtomicInteger();
        next.addEventListener(new AtmosphereResourceEventListenerAdapter() {
            @Override
            public void onBroadcast(AtmosphereResourceEvent e) {
                delivered.incrementAndGet();
            }
        });
        next.suspend(-1);

        b.removeAtmosphereResource(old);
        b.broadcast("message", next).get(3, TimeUnit.SECONDS);

        long end = System.currentTimeMillis() + 3000;
        while (delivered.get() == 0 && System.currentTimeMillis() < end) {
            Thread.sleep(10);
        }
        assertEquals(delivered.get(), 1, "message to the current resource not delivered");
    }
}

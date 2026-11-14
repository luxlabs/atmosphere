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

import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;

/**
 * Closing the request n removes from the resource factory only the object of n, never a request n+1 with the same
 * UUID; when n is the registered object it is still removed.
 */
public class ResourceFactoryIdentityTest {

    private SameUuidResources env;
    private AtmosphereResourceFactory factory;
    private Broadcaster b;

    @BeforeMethod
    public void setUp() {
        env = new SameUuidResources();
        factory = env.config.resourcesFactory();
        b = env.broadcaster("identity");
    }

    @AfterMethod
    public void tearDown() {
        b.destroy();
        env.destroy();
    }

    @Test
    public void staleUnRegisterKeepsCurrentRegistration() {
        AtmosphereResourceImpl old = env.resource(b);
        AtmosphereResourceImpl next = env.resource(b);
        factory.registerUuidForFindCandidate(old);
        factory.registerUuidForFindCandidate(next);

        factory.unRegisterUuidForFindCandidate(old);

        assertSame(factory.find(SameUuidResources.UUID), next);
    }

    @Test
    public void unRegisterOfCurrentStillRemoves() {
        AtmosphereResourceImpl old = env.resource(b);
        factory.registerUuidForFindCandidate(old);

        factory.unRegisterUuidForFindCandidate(old);

        assertNull(factory.find(SameUuidResources.UUID));
    }

    @Test
    public void staleCancelKeepsCurrentResource() throws Exception {
        AtmosphereResourceImpl old = env.resource(b);
        old.suspend(-1);
        b.removeAtmosphereResource(old);
        AtmosphereResourceImpl next = env.resource(b);
        next.suspend(-1);
        assertSame(factory.find(SameUuidResources.UUID), next);
        assertTrue(SameUuidResources.isMember(b, next));

        old.cancel();

        assertSame(factory.find(SameUuidResources.UUID), next, "factory lost the current resource");
        assertTrue(SameUuidResources.isMember(b, next), "broadcaster lost the current resource");
    }

    @Test
    public void cancelOfCurrentStillRemoves() throws Exception {
        AtmosphereResourceImpl old = env.resource(b);
        old.suspend(-1);
        assertSame(factory.find(SameUuidResources.UUID), old);
        assertTrue(SameUuidResources.isMember(b, old));

        old.cancel();

        assertNull(factory.find(SameUuidResources.UUID));
        assertFalse(SameUuidResources.isMember(b, old));
    }

    @Test
    public void staleResumeKeepsCurrentResource() {
        AtmosphereResourceImpl old = env.resource(b);
        old.suspend(-1);
        b.removeAtmosphereResource(old);
        AtmosphereResourceImpl next = env.resource(b);
        next.suspend(-1);

        old.resume();

        assertSame(factory.find(SameUuidResources.UUID), next, "factory lost the current resource");
        assertTrue(SameUuidResources.isMember(b, next), "broadcaster lost the current resource");
    }

    @Test
    public void resumeOfCurrentStillRemoves() {
        AtmosphereResourceImpl old = env.resource(b);
        old.suspend(-1);

        old.resume();

        assertNull(factory.find(SameUuidResources.UUID));
        assertFalse(SameUuidResources.isMember(b, old));
    }

    @Test
    public void removeByUuidRemovesOnlyTheRegisteredObjectFromBroadcasters() {
        AtmosphereResourceImpl old = env.resource(b);
        AtmosphereResourceImpl next = env.resource(b);
        next.suspend(-1);
        Broadcaster other = env.broadcaster("identity-other");
        try {
            other.addAtmosphereResource(next);
            assertTrue(SameUuidResources.isMember(other, next));

            assertSame(factory.remove(SameUuidResources.UUID), next);

            assertNull(factory.find(SameUuidResources.UUID));
            assertFalse(SameUuidResources.isMember(b, next));
            assertFalse(SameUuidResources.isMember(other, next));
            assertFalse(SameUuidResources.isMember(b, old));
        } finally {
            other.destroy();
        }
    }
}

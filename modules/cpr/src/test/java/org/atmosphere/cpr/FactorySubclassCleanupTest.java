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

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;

/**
 * A subclass of DefaultAtmosphereResourceFactory that keeps its own index and cleans it in an override of
 * remove(String): closing the registered resource still goes through that override, exactly once; closing a
 * stale request n, while the request n+1 with the same UUID is registered, does not call it and leaves n+1 in
 * both the factory and the subclass index.
 */
public class FactorySubclassCleanupTest {

    static final class IndexingFactory extends DefaultAtmosphereResourceFactory {
        final ConcurrentHashMap<String, AtmosphereResource> index = new ConcurrentHashMap<String, AtmosphereResource>();
        final AtomicInteger removeCalls = new AtomicInteger();

        @Override
        public void registerUuidForFindCandidate(AtmosphereResource r) {
            super.registerUuidForFindCandidate(r);
            index.put(r.uuid(), r);
        }

        @Override
        public AtmosphereResource remove(String uuid) {
            removeCalls.incrementAndGet();
            index.remove(uuid);
            return super.remove(uuid);
        }
    }

    private SameUuidResources env;
    private IndexingFactory factory;
    private Broadcaster b;

    @BeforeMethod
    public void setUp() {
        env = new SameUuidResources();
        factory = new IndexingFactory();
        env.framework.arFactory = factory;
        factory.configure(env.config);
        assertSame(env.config.resourcesFactory(), factory);
        b = env.broadcaster("identity");
    }

    @AfterMethod
    public void tearDown() {
        b.destroy();
        env.destroy();
    }

    @Test
    public void resumeOfCurrentCallsSubclassCleanup() {
        AtmosphereResourceImpl r = env.resource(b);
        r.suspend(-1);
        assertSame(factory.index.get(SameUuidResources.UUID), r);

        r.resume();

        assertEquals(factory.removeCalls.get(), 1, "remove(String) override not called once");
        assertTrue(factory.index.isEmpty(), "subclass index retains the closed resource");
        assertNull(factory.find(SameUuidResources.UUID));
        assertFalse(SameUuidResources.isMember(b, r));
    }

    @Test
    public void cancelOfCurrentCallsSubclassCleanup() throws Exception {
        AtmosphereResourceImpl r = env.resource(b);
        r.suspend(-1);

        r.cancel();

        assertEquals(factory.removeCalls.get(), 1, "remove(String) override not called once");
        assertTrue(factory.index.isEmpty(), "subclass index retains the closed resource");
        assertNull(factory.find(SameUuidResources.UUID));
    }

    @Test
    public void staleResumeDoesNotCallSubclassCleanupForTheNewResource() {
        AtmosphereResourceImpl old = env.resource(b);
        old.suspend(-1);
        b.removeAtmosphereResource(old);
        AtmosphereResourceImpl next = env.resource(b);
        next.suspend(-1);

        old.resume();

        assertEquals(factory.removeCalls.get(), 0, "remove(String) called for the UUID of the current resource");
        assertSame(factory.index.get(SameUuidResources.UUID), next, "subclass index lost the current resource");
        assertSame(factory.find(SameUuidResources.UUID), next, "factory lost the current resource");
        assertTrue(SameUuidResources.isMember(b, next), "broadcaster lost the current resource");
        assertFalse(SameUuidResources.isMember(b, old));
    }
}

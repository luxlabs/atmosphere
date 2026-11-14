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

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;

/**
 * The identity condition used while the resource of request n is being closed applies only to that removal: a new,
 * explicit call to remove(String) made on the same thread by a synchronous callback keeps its public contract
 * (remove whatever is registered under the uuid), and the condition does not survive an exception.
 */
public class FactoryReentryTest {

    private SameUuidResources env;
    private Broadcaster b;

    @BeforeMethod
    public void setUp() {
        env = new SameUuidResources();
        b = env.broadcaster("identity");
    }

    @AfterMethod
    public void tearDown() {
        b.destroy();
        env.destroy();
    }

    @Test
    public void explicitRemoveFromRemovalCallbackKeepsItsContract() {
        final AtmosphereRequest q = AtmosphereRequest.newInstance();
        q.header(HeaderConfig.X_ATMOSPHERE_TRANSPORT, "long-polling");
        q.header(HeaderConfig.X_ATMOSPHERE_TRACKING_ID, SameUuidResources.UUID);
        final ResponseErrorIdentityTest.FailingWriter writer = new ResponseErrorIdentityTest.FailingWriter();
        AtmosphereResponse response = new AtmosphereResponse(writer, q, false);
        response.setHeader(HeaderConfig.X_ATMOSPHERE_TRACKING_ID, SameUuidResources.UUID);
        final AtmosphereResourceImpl old = new AtmosphereResourceImpl();
        old.initialize(env.config, b, q, response, new SameUuidResources.NoOpAsyncSupport(), env.handler);
        q.setAttribute(FrameworkConfig.ATMOSPHERE_RESOURCE, old);
        old.suspend(-1);

        final AtomicReference<AtmosphereResource> next = new AtomicReference<AtmosphereResource>();
        final AtomicReference<AtmosphereResource> removedByCallback = new AtomicReference<AtmosphereResource>();
        b.addBroadcasterListener(new BroadcasterListenerAdapter() {
            @Override
            public void onRemoveAtmosphereResource(Broadcaster broadcaster, AtmosphereResource r) {
                if (r != old || next.get() != null) return;
                AtmosphereResourceImpl n1 = env.resource(b);
                n1.suspend(-1);
                next.set(n1);
                removedByCallback.set(env.config.resourcesFactory().remove(SameUuidResources.UUID));
            }
        });

        writer.armed = true;
        try {
            response.getOutputStream().write("late".getBytes());
            fail("expected IOException");
        } catch (IOException expected) {
            // handled by AtmosphereResponse.handleException before being rethrown
        }

        assertNotNull(next.get(), "removal callback not called");
        assertSame(removedByCallback.get(), next.get(), "explicit remove(uuid) from the callback did not remove the registered resource");
        assertNull(env.config.resourcesFactory().find(SameUuidResources.UUID), "registered resource still in the factory");
        assertFalse(SameUuidResources.isMember(b, next.get()), "registered resource still member of the broadcaster");
        assertFalse(SameUuidResources.isMember(b, old));
    }

    static final class ThrowingFactory extends DefaultAtmosphereResourceFactory {
        volatile boolean fail = true;

        @Override
        public AtmosphereResource remove(String uuid) {
            if (fail) {
                fail = false;
                throw new IllegalStateException("cleanup failure (test)");
            }
            return super.remove(uuid);
        }
    }

    @Test
    public void conditionDoesNotSurviveAnException() {
        ThrowingFactory factory = new ThrowingFactory();
        env.framework.arFactory = factory;
        factory.configure(env.config);
        AtmosphereResourceImpl old = env.resource(b);
        old.suspend(-1);
        try {
            factory.removeInstance(old);
            fail("expected IllegalStateException");
        } catch (IllegalStateException expected) {
            // thrown by the override
        }
        assertSame(factory.find(SameUuidResources.UUID), old);

        AtmosphereResourceImpl next = env.resource(b);
        b.removeAtmosphereResource(old);
        next.suspend(-1);
        assertSame(factory.find(SameUuidResources.UUID), next);

        assertSame(factory.remove(SameUuidResources.UUID), next, "explicit remove(uuid) after the exception did not remove the registered resource");
        assertNull(factory.find(SameUuidResources.UUID));
        assertFalse(SameUuidResources.isMember(b, next));
        assertTrue(b.getAtmosphereResources().isEmpty());
    }
}

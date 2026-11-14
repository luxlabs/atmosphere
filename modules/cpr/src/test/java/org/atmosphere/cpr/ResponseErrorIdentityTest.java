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

import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;

/**
 * An I/O error on the response of request n removes from the factory and the broadcasters only the resource of n,
 * never a request n+1 with the same UUID; when n is the current resource it is still removed.
 */
public class ResponseErrorIdentityTest {

    static final class FailingWriter extends AsyncIOWriterAdapter {
        volatile boolean armed;

        @Override
        public AsyncIOWriter write(AtmosphereResponse r, byte[] data) throws IOException {
            if (armed) throw new IOException("broken pipe (test)");
            return this;
        }

        @Override
        public AsyncIOWriter write(AtmosphereResponse r, String data) throws IOException {
            if (armed) throw new IOException("broken pipe (test)");
            return this;
        }
    }

    private SameUuidResources env;
    private Broadcaster b;
    private FailingWriter writer;
    private AtmosphereResponse oldResponse;

    @BeforeMethod
    public void setUp() {
        env = new SameUuidResources();
        b = env.broadcaster("identity");
        writer = new FailingWriter();
    }

    @AfterMethod
    public void tearDown() {
        b.destroy();
        env.destroy();
    }

    private AtmosphereResourceImpl oldResourceWithFailingResponse() {
        AtmosphereRequest q = AtmosphereRequest.newInstance();
        q.header(HeaderConfig.X_ATMOSPHERE_TRANSPORT, "long-polling");
        q.header(HeaderConfig.X_ATMOSPHERE_TRACKING_ID, SameUuidResources.UUID);
        oldResponse = new AtmosphereResponse(writer, q, false);
        oldResponse.setHeader(HeaderConfig.X_ATMOSPHERE_TRACKING_ID, SameUuidResources.UUID);
        AtmosphereResourceImpl r = new AtmosphereResourceImpl();
        r.initialize(env.config, b, q, oldResponse, new SameUuidResources.NoOpAsyncSupport(), env.handler);
        q.setAttribute(FrameworkConfig.ATMOSPHERE_RESOURCE, r);
        return r;
    }

    private void failWrite() {
        writer.armed = true;
        try {
            oldResponse.getOutputStream().write("late".getBytes());
            fail("expected IOException");
        } catch (IOException expected) {
            // handled by AtmosphereResponse.handleException before being rethrown
        }
    }

    @Test
    public void staleResponseErrorKeepsCurrentResource() {
        AtmosphereResourceImpl old = oldResourceWithFailingResponse();
        old.suspend(-1);
        b.removeAtmosphereResource(old);
        AtmosphereResourceImpl next = env.resource(b);
        next.suspend(-1);
        assertSame(env.config.resourcesFactory().find(SameUuidResources.UUID), next);

        failWrite();

        assertSame(env.config.resourcesFactory().find(SameUuidResources.UUID), next, "factory lost the current resource");
        assertTrue(SameUuidResources.isMember(b, next), "broadcaster lost the current resource");
    }

    @Test
    public void responseErrorOfCurrentStillRemoves() {
        AtmosphereResourceImpl old = oldResourceWithFailingResponse();
        old.suspend(-1);
        assertSame(env.config.resourcesFactory().find(SameUuidResources.UUID), old);
        assertTrue(SameUuidResources.isMember(b, old));

        failWrite();

        assertNull(env.config.resourcesFactory().find(SameUuidResources.UUID));
        assertFalse(SameUuidResources.isMember(b, old));
    }
}

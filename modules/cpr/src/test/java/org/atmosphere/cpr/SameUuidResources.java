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

import org.atmosphere.cache.UUIDBroadcasterCache;
import org.atmosphere.handler.AbstractReflectorAtmosphereHandler;

import javax.servlet.ServletConfig;

/**
 * Test support for the 2.2.13.vaadin1.1 identity fix: an in-memory Atmosphere runtime (no socket, no servlet
 * container) and LONG_POLLING resources that share one tracking UUID, as the requests n and n+1 of a client
 * that renews its long-polling GET.
 */
final class SameUuidResources {

    static final String UUID = "f2e-shared-uuid";

    final AtmosphereFramework framework;
    final AtmosphereConfig config;
    final DefaultBroadcasterFactory broadcasterFactory;
    final AtmosphereHandler handler = new AbstractReflectorAtmosphereHandler() {
        @Override
        public void onRequest(AtmosphereResource r) {
        }
    };

    SameUuidResources() {
        framework = new AtmosphereFramework(false, false);
        config = framework.getAtmosphereConfig();
        config.setSupportSession(false);
        framework.setBroadcasterCacheClassName(UUIDBroadcasterCache.class.getName());
        broadcasterFactory = new DefaultBroadcasterFactory();
        broadcasterFactory.configure(DefaultBroadcaster.class, "NEVER", config);
        framework.setBroadcasterFactory(broadcasterFactory);
    }

    Broadcaster broadcaster(String id) {
        return broadcasterFactory.lookup(id, true);
    }

    AtmosphereResourceImpl resource(Broadcaster b, AsyncSupport<AtmosphereResource> asyncSupport) {
        AtmosphereRequest q = AtmosphereRequest.newInstance();
        q.header(HeaderConfig.X_ATMOSPHERE_TRANSPORT, "long-polling");
        q.header(HeaderConfig.X_ATMOSPHERE_TRACKING_ID, UUID);
        AtmosphereResponse p = AtmosphereResponse.newInstance(q);
        AtmosphereResourceImpl r = new AtmosphereResourceImpl();
        r.initialize(config, b, q, p, asyncSupport, handler);
        return r;
    }

    AtmosphereResourceImpl resource(Broadcaster b) {
        return resource(b, new NoOpAsyncSupport());
    }

    static boolean isMember(Broadcaster b, AtmosphereResource r) {
        for (AtmosphereResource x : b.getAtmosphereResources()) {
            if (x == r) return true;
        }
        return false;
    }

    void destroy() {
        broadcasterFactory.destroy();
    }

    static class NoOpAsyncSupport implements AsyncSupport<AtmosphereResource> {
        public String getContainerName() {
            return "memory";
        }

        public void init(ServletConfig sc) {
        }

        public Action service(AtmosphereRequest req, AtmosphereResponse res) {
            return Action.CONTINUE;
        }

        public void action(AtmosphereResource r) {
        }

        public boolean supportWebSocket() {
            return false;
        }

        public AsyncSupport complete(AtmosphereResource r) {
            return this;
        }
    }
}

/*
 * © 2017 Sam Sun (@samczsun)
 * © 2022-2026 Nicolas Baumann (@nbauma109)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.heliosdecompiler.transformerapi.decompilers.cfr;

import java.util.HashMap;
import java.util.Map;

/**
 * Represents settings which can be used to configure the particular decompiling session.
 * <p>
 * Since CFR has its own internal settings layout, that will be used here. See {@link org.benf.cfr.reader.util.getopt.OptionsImpl}
 */
public class CFRSettings {
    private final Map<String, String> internalSettings;

    public CFRSettings() {
        this(new HashMap<>());
    }

    public CFRSettings(Map<String, String> internalSettings) {
        this.internalSettings = internalSettings;
    }

    /**
     * Set the given key to the given value. Keys can be found in {@link org.benf.cfr.reader.util.getopt.OptionsImpl}
     *
     * @return The same instance, for chaining
     */
    public CFRSettings set(String key, String value) {
        this.internalSettings.put(key, value);
        return this;
    }

    public Map<String, String> getSettings() {
        return this.internalSettings;
    }

    public static Map<String, String> defaults() {
        return Map.of("showversion", "false");
    }

    public static Map<String, String> lineNumbers() {
        // Realignment expects the initializers of the fields at their declarations: don't rely on CFR's default
        return Map.of("showversion", "false", "trackbytecodeloc", "true", "liftconstructorinit", "true");
    }
}

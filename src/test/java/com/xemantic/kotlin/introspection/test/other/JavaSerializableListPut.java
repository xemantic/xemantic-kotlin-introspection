/*
 * xemantic-kotlin-introspection - Kotlin API introspection of the classpath, rendering LLM-friendly signatures
 * Copyright (C) 2026  Kazimierz Pogoda / Xemantic
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.xemantic.kotlin.introspection.test.other;

import java.io.Serializable;
import java.util.List;

/**
 * A Java class taking a list of platform elements, implementing {@code Serializable}.
 */
public class JavaSerializableListPut implements Serializable {

    public void put(List<String> a) {}

    /**
     * Implements {@code Serializable} again, reached along two paths then, of no type arguments to disagree on.
     */
    public static class Twice extends JavaSerializableListPut implements Serializable {}

}

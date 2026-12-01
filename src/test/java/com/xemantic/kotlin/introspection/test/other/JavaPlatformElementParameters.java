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

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares methods taking arrays and collections of platform elements, or of elements annotated,
 * which kotlinc takes as flexible, like {@code Array<(out) String!>!}, and one returning them.
 */
public class JavaPlatformElementParameters {

    public void arrays(String[] a, @Nullable String[] b, String @NotNull [] c, @NotNull String[] d, Object[] e, String[][] f) {}

    public void collections(
        Collection<Integer> a,
        Collection<@NotNull Integer> b,
        List<String[]> c,
        Map<String, Integer> d,
        Collection<? super Integer> e,
        Collection<? extends Number> f
    ) {}

    public <T> void generic(List<T> a) {}

    @SafeVarargs
    public final void lists(List<Integer>... a) {}

    public List<String[]> result() {
        return null;
    }

}

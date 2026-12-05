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
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares methods taking arrays and collections of platform elements, or of elements annotated,
 * which kotlinc takes as flexible, like {@code Array<(out) String!>!}, and one returning them,
 * also collections of arrays of elements annotated nullable, and of Java final classes, an enum class, a record, and an open class,
 * collections of collections,
 * and collections and arrays of them nested in an {@code Iterable}, a Java array, or a vararg, which kotlinc does not check
 * against a mutable collection type.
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

    public void nullableElementArrays(List<@Nullable String[]> a, List<@Nullable String[][]> b, Map<String, @Nullable String[]> c) {}

    public void uncheckedElements(Iterable<@Nullable String[]> a, List<@Nullable String[]>[] b, Iterable<List<Object[]>> c, List<CharSequence>[] d) {}

    @SafeVarargs
    public final void charSequenceLists(List<CharSequence>... a) {}

    public void openElementArrays(List<Object[]> a, List<CharSequence[]> b, List<List<@Nullable String>[]> c, List<List<Object[]>> d) {}

    public void collectionArrays(List<List<String>[]> a, List<Set<String>[]> b, Map<String, List<String>[]> c) {}

    public void nestedCollections(List<List<Object>> a, List<Set<String>> b, Map<String, List<Object>> c) {}

    public void projectedArrays(List<Class<? extends Integer>[]> a) {}

    public void nullableListArrays(List<@Nullable List<String[]>[]> a) {}

    public void finalElements(List<java.util.UUID> a, List<Final> b, List<Constant> c, List<Point> d, List<Open> e) {}

    public static final class Final {}

    public enum Constant {
        BODY {
            @Override
            public String toString() {
                return "body";
            }
        },
        PLAIN
    }

    public record Point(int x) {}

    public static class Open {}

    public List<String[]> result() {
        return null;
    }

}

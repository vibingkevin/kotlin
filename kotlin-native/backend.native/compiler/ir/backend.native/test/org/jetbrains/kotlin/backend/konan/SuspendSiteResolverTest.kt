/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.backend.konan.lower.SuspendSiteResolver
import org.jetbrains.kotlin.builtins.DefaultBuiltIns
import org.jetbrains.kotlin.descriptors.impl.ModuleDescriptorImpl
import org.jetbrains.kotlin.ir.builders.declarations.buildClass
import org.jetbrains.kotlin.ir.builders.declarations.buildFun
import org.jetbrains.kotlin.ir.declarations.impl.IrFactoryImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrFileImpl
import org.jetbrains.kotlin.ir.declarations.impl.IrModuleFragmentImpl
import org.jetbrains.kotlin.ir.symbols.impl.IrFileSymbolImpl
import org.jetbrains.kotlin.ir.types.impl.IrErrorTypeImpl
import org.jetbrains.kotlin.ir.util.NaiveSourceBasedFileEntryImpl
import org.jetbrains.kotlin.ir.util.sourceFileWhenInlined
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.storage.LockBasedStorageManager
import org.jetbrains.kotlin.types.Variance
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SuspendSiteResolverTest {
    @Test
    fun `lifted local members resolve offsets in their original file`() {
        val descriptor = ModuleDescriptorImpl(
            Name.special("<suspend-sites>"), LockBasedStorageManager("suspend-sites"), DefaultBuiltIns.Instance,
        )
        val module = IrModuleFragmentImpl(descriptor)
        val caller = NaiveSourceBasedFileEntryImpl("Caller.kt", intArrayOf(0, 100), 200)
        val original = NaiveSourceBasedFileEntryImpl("Original.kt", intArrayOf(0, 10, 20, 30), 40)
        val file = IrFileImpl(caller, IrFileSymbolImpl(), FqName("sample"), module)
        val localClass = IrFactoryImpl.buildClass { name = Name.identifier("Lifted") }.apply {
            parent = file
            sourceFileWhenInlined = original
        }
        val function = IrFactoryImpl.buildFun {
            name = Name.identifier("invokeSuspend")
            returnType = IrErrorTypeImpl(null, emptyList(), Variance.INVARIANT)
        }.apply { parent = localClass }
        val resolver = SuspendSiteResolver()
        val inherited = resolver.resolve(function, 25)
        assertEquals("Original.kt", inherited.file)
        assertEquals(3, inherited.line)
        function.sourceFileWhenInlined = original
        val direct = resolver.resolve(function, 15)
        assertEquals("Original.kt", direct.file)
        assertEquals(2, direct.line)
    }
}

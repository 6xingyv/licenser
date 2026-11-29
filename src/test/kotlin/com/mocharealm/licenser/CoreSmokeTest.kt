package com.mocharealm.licenser

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoreSmokeTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun coreRegression() = CoreSmoke.main(arrayOf(folder.newFolder().absolutePath))
    @Test fun xmlConverterRegression() = ImportFixture.main(arrayOf(folder.newFolder().absolutePath))
}

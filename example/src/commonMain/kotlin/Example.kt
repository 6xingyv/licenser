import app.generated.ThirdPartyLicenses

fun dependencyNames(): List<String> = ThirdPartyLicenses.projects.map { it.name }

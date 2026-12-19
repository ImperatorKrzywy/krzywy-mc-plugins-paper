rootProject.name = "krzywy-mc-plugins-paper"

include("KrzywyEvents", "KrzywyItems", "KrzywyLootboxes", "KrzywyScoreboard", "KrzywyCoins")

project(":KrzywyEvents").projectDir = file("plugins/KrzywyEvents")
project(":KrzywyItems").projectDir = file("plugins/KrzywyItems")
project(":KrzywyLootboxes").projectDir = file("plugins/KrzywyLootboxes")
project(":KrzywyScoreboard").projectDir = file("plugins/KrzywyScoreboard")
project(":KrzywyCoins").projectDir = file("plugins/KrzywyCoins")

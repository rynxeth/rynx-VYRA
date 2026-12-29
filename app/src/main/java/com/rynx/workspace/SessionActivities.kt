package com.rynx.workspace

import android.app.Activity

class Session1Activity : WorkspaceActivity() { override val defaultWorkspaceId = 1 }
class Session2Activity : WorkspaceActivity() { override val defaultWorkspaceId = 2 }
class Session3Activity : WorkspaceActivity() { override val defaultWorkspaceId = 3 }
class Session4Activity : WorkspaceActivity() { override val defaultWorkspaceId = 4 }
class Session5Activity : WorkspaceActivity() { override val defaultWorkspaceId = 5 }
class Session6Activity : WorkspaceActivity() { override val defaultWorkspaceId = 6 }
class Session7Activity : WorkspaceActivity() { override val defaultWorkspaceId = 7 }
class Session8Activity : WorkspaceActivity() { override val defaultWorkspaceId = 8 }
class Session9Activity : WorkspaceActivity() { override val defaultWorkspaceId = 9 }
class Session10Activity : WorkspaceActivity() { override val defaultWorkspaceId = 10 }
class Session11Activity : WorkspaceActivity() { override val defaultWorkspaceId = 11 }
class Session12Activity : WorkspaceActivity() { override val defaultWorkspaceId = 12 }
class Session13Activity : WorkspaceActivity() { override val defaultWorkspaceId = 13 }
class Session14Activity : WorkspaceActivity() { override val defaultWorkspaceId = 14 }
class Session15Activity : WorkspaceActivity() { override val defaultWorkspaceId = 15 }
class Session16Activity : WorkspaceActivity() { override val defaultWorkspaceId = 16 }
class Session17Activity : WorkspaceActivity() { override val defaultWorkspaceId = 17 }
class Session18Activity : WorkspaceActivity() { override val defaultWorkspaceId = 18 }
class Session19Activity : WorkspaceActivity() { override val defaultWorkspaceId = 19 }
class Session20Activity : WorkspaceActivity() { override val defaultWorkspaceId = 20 }
class IncognitoActivity : WorkspaceActivity() { override val defaultWorkspaceId = 0 }

internal val HUB_ACTIVITIES: List<Class<out Activity>> = listOf(
    Session1Activity::class.java,
    Session2Activity::class.java,
    Session3Activity::class.java,
    Session4Activity::class.java,
    Session5Activity::class.java,
    Session6Activity::class.java,
    Session7Activity::class.java,
    Session8Activity::class.java,
    Session9Activity::class.java,
    Session10Activity::class.java,
    Session11Activity::class.java,
    Session12Activity::class.java,
    Session13Activity::class.java,
    Session14Activity::class.java,
    Session15Activity::class.java,
    Session16Activity::class.java,
    Session17Activity::class.java,
    Session18Activity::class.java,
    Session19Activity::class.java,
    Session20Activity::class.java
)

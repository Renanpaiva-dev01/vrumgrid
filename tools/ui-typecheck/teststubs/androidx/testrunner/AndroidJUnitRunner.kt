package androidx.test.runner

import android.app.Application

/** Stub mínimo do executor de testes instrumentados (só para checagem de tipos). */
open class AndroidJUnitRunner {
    open fun callApplicationOnCreate(app: Application) {}
}

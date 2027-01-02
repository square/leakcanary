package leakcanary.internal

import android.content.res.Configuration.UI_MODE_TYPE_CAR
import android.content.res.Configuration.UI_MODE_TYPE_NORMAL
import android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
import android.content.res.Configuration.UI_MODE_TYPE_WATCH
import leakcanary.internal.InternalLeakCanary.FormFactor
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

class FormFactorTest {

  @Test fun `Android Automotive device is a car`() {
    val formFactor = FormFactor.of(UI_MODE_TYPE_CAR, hasAutomotiveFeature = true)

    assertThat(formFactor).isEqualTo(FormFactor.CAR)
  }

  @Test fun `phone in car mode is a mobile`() {
    val formFactor = FormFactor.of(UI_MODE_TYPE_CAR, hasAutomotiveFeature = false)

    assertThat(formFactor).isEqualTo(FormFactor.MOBILE)
  }

  @Test fun `phone is a mobile`() {
    val formFactor = FormFactor.of(UI_MODE_TYPE_NORMAL, hasAutomotiveFeature = false)

    assertThat(formFactor).isEqualTo(FormFactor.MOBILE)
  }

  @Test fun `television is a tv`() {
    val formFactor = FormFactor.of(UI_MODE_TYPE_TELEVISION, hasAutomotiveFeature = false)

    assertThat(formFactor).isEqualTo(FormFactor.TV)
  }

  @Test fun `watch is a watch`() {
    val formFactor = FormFactor.of(UI_MODE_TYPE_WATCH, hasAutomotiveFeature = false)

    assertThat(formFactor).isEqualTo(FormFactor.WATCH)
  }
}

/*
 * Copyright (c) 2023-present Snowplow Analytics Ltd.
 * All rights reserved.
 *
 * This software is made available by Snowplow Analytics, Ltd.,
 * under the terms of the Snowplow Limited Use License Agreement, Version 1.1
 * located at https://docs.snowplow.io/limited-use-license-1.1
 * BY INSTALLING, DOWNLOADING, ACCESSING, USING OR DISTRIBUTING ANY PORTION
 * OF THE SOFTWARE, YOU AGREE TO THE TERMS OF SUCH LICENSE AGREEMENT.
 */
package com.snowplowanalytics.snowplow
package event.recovery

import java.net.{URLDecoder, URLEncoder}
import java.nio.charset.StandardCharsets.UTF_8
import cats.syntax.either._
import org.scalatest._
import org.scalatest.matchers.should.Matchers._
import org.scalatest.wordspec.AnyWordSpec
import org.scalatestplus.scalacheck.ScalaCheckPropertyChecks
import gens._

import util.querystring._
import org.scalacheck.Shrink
import org.scalacheck.Arbitrary.arbitrary

class QuerystringSpec extends AnyWordSpec with ScalaCheckPropertyChecks with EitherValues {
  implicit val noShrink: Shrink[String] = Shrink.shrinkAny

  "querystring" should {
    "extract params from string" in {
      forAll(querystringGen(paramGen)) { qs =>
        val p = params(qs)
        p.value.size shouldEqual qs.split("&").size
      }
    }
    "fix known querystring issues" in {
      val issues =
        "e={ue}&tv=${js}&ue_px={{unknown}}&pv=[pv !@]&er=(aaa,bbb)&zx=iglu:test&xz='lorem'"
      val expected = Map(
        "e"     -> "%7Bue%7D",
        "tv"    -> "$%7Bjs%7D",
        "pv"    -> "[pv+!@]",
        "ue_px" -> "%7B%7Bunknown%7D%7D",
        "er"    -> "(aaa,bbb)",
        "zx"    -> "iglu:test",
        "xz"    -> "'lorem'"
      )
      val recovered = params(issues).map(_.mapValues(clean)).value
      recovered shouldEqual expected
      mkQS(
        recovered
      ) shouldEqual "e=%7Bue%7D&zx=iglu:test&tv=$%7Bjs%7D&pv=[pv+!@]&xz='lorem'&ue_px=%7B%7Bunknown%7D%7D&er=(aaa,bbb)"
      javaDecode(mkQS(recovered)) should be('right)
    }
    "not manipulate iglu uris" in {
      val uri = "iglu:com.snowplowanalytics.snowplow/recoveries/jsonschema/4-0-0"
      clean(uri) shouldEqual uri
      javaDecode(uri) should be('right)
    }
    "fix special characters" in {
      // clean keeps reserved characters, "~" and %-escapes as they are, where URLEncoder encodes
      // them, so the two only agree on strings without those characters. Those are covered below.
      forAll(arbitrary[String].map(_.filterNot(c => keptAsIs.indexOf(c.toInt) >= 0))) { (p: String) =>
        javaEncode(p).value shouldEqual clean(p)
      }
    }
    "keep reserved characters and valid %-escapes as they are" in {
      clean(keptAsIs.filterNot(_ == '%')) shouldEqual keptAsIs.filterNot(_ == '%')
      clean("a/b") shouldEqual "a/b"
      clean("%2F%e2%82%ac") shouldEqual "%2F%e2%82%ac"
      clean("100%") shouldEqual "100%25"
    }
    "convert strings to lists of NVPs and back" in {
      forAll(querystringGen(validParamGen)) { qs =>
        params(qs).map(toNVP).map(fromNVP).value shouldEqual javaDecode(qs).value
      }
    }
    "produce BadRow for invalid line data" in {
      orBadRow(null, None) should be('left)
    }
  }

  // Characters clean does not encode: RFC 3986 reserved characters, "~" and "%" (when it starts an escape)
  val keptAsIs = ":/#[]@!$&'()*+,;=~%"

  val mkQS: Map[String, String] => String             = _.map { case (k, v) => s"$k=$v" }.mkString("&")
  val javaEncode: String => Either[Throwable, String] = x => Either.catchNonFatal(URLEncoder.encode(x, UTF_8.toString))
  val javaDecode: String => Either[Throwable, String] = x => Either.catchNonFatal(URLDecoder.decode(x, UTF_8.toString))
}

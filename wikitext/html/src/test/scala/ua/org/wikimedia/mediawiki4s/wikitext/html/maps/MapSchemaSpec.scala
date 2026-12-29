package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpJson

class MapSchemaSpec extends AnyFlatSpec with Matchers:

  private def isValid(text: String) = PhpJson.read(text) match
    case Right(PhpJson.Items(all)) => MapSchema.isValid(all)
    case Right(one)                => MapSchema.isValid(Vector(one))
    case Left(fault)               => throw fault

  private val point = """"type":"Point","coordinates":[1,2]"""

  private def feature(more: String) = s"""{"type":"Feature","geometry":null$more}"""
  private def styled(style: String) = feature(s""","properties":{$style}""")
  private def shaped(name: String, coordinates: String) =
    s"""{"type":"$name","coordinates":$coordinates}"""
  private def crs(text: String) = s"""{$point,"crs":$text}"""
  private def external(more: String) = s"""{"type":"ExternalData",$more}"""

  /** For each definition of the schema what is right and what is wrong. */
  private val definitions = Vector(
    "root" -> (Vector(s"{$point}", "[]"), Vector("""{"type":"Circle"}""", "{}")),
    "crs" -> (
      Vector(crs("""{"type":"name","properties":{"name":"x"}}""")),
      Vector(
        crs("null"),
        crs("{}"),
        crs("""{"type":"name"}"""),
        crs("5"),
        crs("""{"type":"name","properties":{"name":"x"},"more":1}"""),
        crs("""{"type":"other","properties":{"name":"x"}}""")
      )
    ),
    "namedCrs" -> (
      Vector(crs("""{"type":"name","properties":{"name":""}}""")),
      Vector(
        crs("""{"type":"name","properties":{"name":5}}"""),
        crs("""{"type":"name","properties":{"name":"x","a":1}}"""),
        crs("""{"type":"name","properties":{}}""")
      )
    ),
    "linkedCrs" -> (
      Vector(
        crs("""{"type":"link","properties":{"href":"https://example.org/a?b#c"}}"""),
        crs("""{"type":"link","properties":{"href":"data:x","a":1}}""")
      ),
      Vector(crs("""{"type":"link","properties":{"type":"proj4"}}"""))
    ),
    "linkedObject" -> (
      Vector(crs("""{"type":"link","properties":{"href":"urn:x","type":"proj4"}}""")),
      Vector(
        crs("""{"type":"link","properties":{"href":"x"}}"""),
        crs("""{"type":"link","properties":{"href":"https://a..b/"}}"""),
        crs("""{"type":"link","properties":{"href":"https://a:70000/"}}"""),
        crs("""{"type":"link","properties":{"href":"urn:x","type":1}}""")
      )
    ),
    "bbox" -> (
      Vector(s"""{$point,"bbox":[1,2.5]}""", s"""{$point,"bbox":[]}"""),
      Vector(s"""{$point,"bbox":["1"]}""", s"""{$point,"bbox":null}""")
    ),
    "geometry" -> (
      Vector(s"""{"type":"Feature","geometry":{$point}}""", feature("")),
      Vector(
        """{"type":"Feature","geometry":{"coordinates":[1,2]}}""",
        """{"type":"Feature","geometry":5}""",
        """{"type":"Feature","geometry":[]}"""
      )
    ),
    "primitiveGeometry" -> (
      Vector(
        shaped("Point", "[1,2,3,4]"),
        shaped("MultiPoint", "[]"),
        shaped("MultiLineString", "[]"),
        shaped("MultiPolygon", "[[]]")
      ),
      Vector("""{"type":"Point"}""", shaped("Point", "null"), shaped("point", "[1,2]"))
    ),
    "position" -> (
      Vector(shaped("Point", "[-1.5,1e300]")),
      Vector(shaped("Point", "[1]"), shaped("Point", "[1,\"2\"]"), shaped("Point", "{}"))
    ),
    "positionArray" -> (
      Vector(shaped("MultiPoint", "[[1,2]]")),
      Vector(shaped("MultiPoint", "[1,2]"), shaped("MultiPoint", "[[1]]"))
    ),
    "lineString" -> (
      Vector(shaped("LineString", "[[1,2],[3,4]]"), shaped("MultiLineString", "[[[1,2],[3,4]]]")),
      Vector(shaped("LineString", "[[1,2]]"), shaped("LineString", "[]"))
    ),
    "linearRing" -> (
      Vector(shaped("Polygon", "[[[1,2],[3,4],[5,6],[7,8]]]")),
      Vector(shaped("Polygon", "[[[1,2],[3,4],[1,2]]]"))
    ),
    "polygon" -> (
      Vector(shaped("Polygon", "[]"), shaped("MultiPolygon", "[[[[1,2],[3,4],[5,6],[7,8]]]]")),
      Vector(shaped("Polygon", "[[1,2]]"), shaped("MultiPolygon", "[[[1,2]]]"))
    ),
    "geometryCollection" -> (
      Vector(
        s"""{"type":"GeometryCollection","geometries":[{$point}]}""",
        """{"type":"GeometryCollection","geometries":[]}"""
      ),
      Vector(
        """{"type":"GeometryCollection"}""",
        """{"type":"GeometryCollection","geometries":[null]}""",
        """{"type":"GeometryCollection","geometries":{}}"""
      )
    ),
    "feature" -> (
      Vector(feature(""","id":"a""""), feature(""","id":1.5""")),
      Vector("""{"type":"Feature"}""", feature(""","id":null"""), feature(""","properties":null"""))
    ),
    "featureCollection" -> (
      // Nobody asks what a feature is there when it is no object
      Vector("""{"type":"FeatureCollection","features":[{"geometry":null},5,[1],null]}"""),
      Vector(
        """{"type":"FeatureCollection"}""",
        """{"type":"FeatureCollection","features":[{}]}""",
        """{"type":"FeatureCollection","features":[{"type":"Point","geometry":null}]}"""
      )
    ),
    "externalData" -> (
      Vector(
        external(""""service":"page","title":"x""""),
        external(""""service":"geoshape","ids":"Q1 ,\u00a0Q22\n""""),
        external(""""service":"geoline","ids":["Q1"]"""),
        external(""""service":"geopoint","ids":[]"""),
        external(""""service":"geomask","query":"","properties":{}""")
      ),
      Vector(
        external(""""ids":"Q1""""),
        external(""""service":"page""""),
        external(""""service":"page","title":null"""),
        external(""""service":"geoshape""""),
        external(""""service":"geoshape","ids":"Q0""""),
        external(""""service":"geoshape","ids":["Q1,Q2"]"""),
        external(""""service":"geoshape","ids":"Q1","query":5"""),
        external(""""service":"geoshape","ids":"Q1","properties":null""")
      )
    ),
    "simplestyle" -> (
      Vector(
        styled(""""title":"a","marker-size":"small","marker-symbol":"","x":null"""),
        styled(""""marker-symbol":"-number-1","stroke-width":1e3""")
      ),
      Vector(
        styled(""""title":{"uk":"a"}"""),
        styled(""""description":5"""),
        styled(""""marker-size":"big""""),
        styled(""""marker-symbol":"a b""""),
        styled(""""stroke-width":-1"""),
        styled(""""stroke-width":"1"""")
      )
    ),
    "color" -> (
      Vector(styled(""""fill":"#aBc""""), styled(""""stroke":"012345\n"""")),
      Vector(
        styled(""""fill":"red""""),
        styled(""""marker-color":"#abcd""""),
        styled(""""stroke":5""")
      )
    ),
    "opacity" -> (
      Vector(styled(""""fill-opacity":0,"stroke-opacity":1.0""")),
      Vector(styled(""""fill-opacity":1.01"""), styled(""""stroke-opacity":-0.1"""))
    )
  )

  for (name, (right, wrong)) <- definitions do
    s"The definition $name" should "take what is right alone" in:
      right.filterNot(isValid) shouldBe Vector.empty
      wrong.filter(isValid) shouldBe Vector.empty

  "A long list of ids" should "be read" in:
    isValid(external(s""""service":"geoshape","ids":"${"Q1 , " * 100_000}Q1"""")) shouldBe true

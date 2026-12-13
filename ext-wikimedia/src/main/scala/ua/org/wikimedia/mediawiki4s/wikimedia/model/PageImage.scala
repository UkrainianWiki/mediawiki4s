package ua.org.wikimedia.mediawiki4s.wikimedia.model

/** An image of `prop=pageimages`: its address and its size in pixels. PageImages'
  * `ApiQueryPageImages::setResultValues` (master) sends all three whenever it sends the image. The
  * size of a thumbnail is the thumbnail's (the file's own when the thumbnail is the file itself); a
  * file whose size is unknown (a sound file) reports 0, as `File::getWidth` does.
  */
final case class ImageSource(source: String, width: Int, height: Int)

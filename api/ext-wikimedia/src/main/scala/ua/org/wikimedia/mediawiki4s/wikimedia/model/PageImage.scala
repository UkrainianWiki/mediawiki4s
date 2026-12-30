package ua.org.wikimedia.mediawiki4s.wikimedia.model

/** An image of `prop=pageimages`: its address and its size in pixels. PageImages'
  * `ApiQueryPageImages::setResultValues` (master) sends all three keys whenever it sends the image.
  *
  * @param source
  *   the address, `UrlUtils::expand` of the file's or the thumbnail's URL. `expand` returns
  *   `?string` and the server keeps no fallback, so it may send null; the binding then reads that
  *   image as none (its `thumbnail` or `original` is `None`), since an image without an address is
  *   no image
  * @param width
  *   the width: the thumbnail's (the file's own when the thumbnail is the file itself), or the
  *   file's; `None` when the server sends 0, which `File::getWidth` returns for a size it does not
  *   know (a sound file, a multipage file without dimensions)
  * @param height
  *   the height, as `width` (`File::getHeight`)
  */
final case class ImageSource(source: String, width: Option[Int], height: Option[Int])

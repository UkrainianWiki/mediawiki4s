package ua.org.wikimedia.mediawiki4s.api

import ua.org.wikimedia.mediawiki4s.WikiError

trait ApiCall[+R]:
  def request: ApiRequest
  def decode(response: ApiResponse): R

  /** What `Wiki.call` turns a [[ua.org.wikimedia.mediawiki4s.WikiError]] of the request into; a
    * binding with its own errors overrides it. The default keeps the error.
    */
  def mapError(error: WikiError): WikiError = error

object ApiCall:
  /** `request` is evaluated on every access. */
  def apply[R](request: => ApiRequest)(decode: ApiResponse => R): ApiCall[R] =
    val build = () => request
    val read = decode
    new ApiCall[R]:
      def request: ApiRequest = build()
      def decode(response: ApiResponse): R = read(response)

trait PagedCall[+A]:
  def request: ApiRequest
  def decodeBatch(response: ApiResponse): Vector[A]

  /** What `Wiki.pager` turns a [[ua.org.wikimedia.mediawiki4s.WikiError]] of a step's request into
    * (an unknown action into `ModuleUnavailable`); the default keeps the error.
    */
  def mapError(error: WikiError): WikiError = error

object PagedCall:
  /** `request` is evaluated on every access. */
  def apply[A](request: => ApiRequest)(decodeBatch: ApiResponse => Vector[A]): PagedCall[A] =
    val build = () => request
    val read = decodeBatch
    new PagedCall[A]:
      def request: ApiRequest = build()
      def decodeBatch(response: ApiResponse): Vector[A] = read(response)

  extension [A](call: PagedCall[A])
    /** The same call sent as a form POST (`ApiRequest.post`): a value of its parameters (a search
      * text that may be sensitive) is then in no URL and no access log. Its decoding and its
      * `mapError` are the call's.
      */
    def posted: PagedCall[A] = new PagedCall[A]:
      def request: ApiRequest = call.request.copy(post = true)
      def decodeBatch(response: ApiResponse): Vector[A] = call.decodeBatch(response)
      override def mapError(error: WikiError): WikiError = call.mapError(error)

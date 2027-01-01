# The probes of runs.py with WikiCloth: see ../README.md. It asks a program for each template that a
# page calls, with the values of the call, for each link to the web, with its address and label, and
# for each tag that an extension of it has the name of.
require_relative 'wiki'
require 'wikicloth'

# A parser that notes the calls: a value with a name as a pair, one without as a text.
class Noting < WikiCloth::Parser
  include_resource do |name, values|
    calls << [name, values]
    @options[:pages][name].to_s
  end

  external_link do |address, label|
    weblinks << [address, label.to_s.empty? ? nil : label]
    label.to_s
  end

  def calls = @calls ||= []

  def weblinks = @weblinks ||= []
end

# An extension, as its own of `<poem>`, for the tags that the parser knows as HTML.
class Tags < WikiCloth::Extension
  NAMES = WikiCloth::WikiBuffer::HTMLElement::ALLOWED_ELEMENTS +
          WikiCloth::WikiBuffer::HTMLElement::SHORT_TAGS

  # What a page has of them. They hold for all pages while it runs.
  def self.of(page)
    found = []
    names = NAMES.reject { |name| element_exists?(name) }
    names.each do |name|
      element(name) do |tag|
        found << [tag.element_name, tag.element_attributes]
        tag.element_content
      end
    end
    page.to_html
    found
  ensure
    names.each { |name| html_elements.delete(name) }
  end
end

def value_of(values, name)
  named = values.select { |one| one.is_a?(Hash) }.to_h { |one| [one[:name], one[:value]] }
  placed = values.reject { |one| one.is_a?(Hash) }
  named.fetch(name) { name.match?(/\A[1-9]\d*\z/) ? placed[name.to_i - 1] : nil }
end

serve(->(_) {}, 'program') do |asked|
  next { cannot: asked['row'] } unless %w[read weblinks tags].include?(asked['row'])

  pages = asked['pages'].transform_keys { |title| title.partition(':').last }
  page = Noting.new(data: asked['text'], pages: pages)
  next { tags: Tags.of(page) } if asked['row'] == 'tags'

  page.to_html
  next { weblinks: page.weblinks } if asked['row'] == 'weblinks'

  _, values = page.calls.find { |name, _| name == asked['call'] }
  raise NotFound, 'the parser found no such call' unless values

  { value: value_of(values, asked['name']) }
end

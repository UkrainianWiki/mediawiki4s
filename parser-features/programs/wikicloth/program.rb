# The probes of runs.py with WikiCloth: see ../README.md. It asks a program for each template that a
# page calls, and tells it the values of the call: that is all that it tells of a page's parts.
require_relative 'wiki'
require 'wikicloth'

# A parser that notes the calls: a value with a name as a pair, one without as a text.
class Noting < WikiCloth::Parser
  include_resource do |name, values|
    calls << [name, values]
    @options[:pages][name].to_s
  end

  def calls = @calls ||= []
end

def value_of(values, name)
  named = values.select { |one| one.is_a?(Hash) }.to_h { |one| [one[:name], one[:value]] }
  placed = values.reject { |one| one.is_a?(Hash) }
  named.fetch(name) { name.match?(/\A[1-9]\d*\z/) ? placed[name.to_i - 1] : nil }
end

serve(->(_) {}, 'program') do |asked|
  next { cannot: asked['row'] } unless asked['row'] == 'read'

  pages = asked['pages'].transform_keys { |title| title.partition(':').last }
  page = Noting.new(data: asked['text'], pages: pages)
  page.to_html
  _, values = page.calls.find { |name, _| name == asked['call'] }
  raise NotFound, 'the parser found no such call' unless values

  { value: value_of(values, asked['name']) }
end

# Asks WikiCloth our cases: a line of JSON in, a line of JSON out (see ../README.md).
require_relative 'wiki'

# The kinds of namespaces that the parser tells apart, by their numbers.
KINDS = { -2 => :media, -1 => :special, 1 => :talk, 6 => :file, 10 => :template, 12 => :help,
          14 => :category }.freeze
SWITCHES = %w[notoc toc forcetoc noeditsection].freeze
# The one file that the wiki of the probes has.
EXAMPLE = 'Example.png'
NAMES = '/tmp/names.json'

# The names of a wiki as the parser takes them: a file of the library I18n, from which it reads the
# names of namespaces and switches when it is loaded.
def told(query)
  spaces = KINDS.to_h do |id, kind|
    space = query['namespaces'][id.to_s]
    others = query['namespacealiases'].select { |one| one['id'] == id }.map { |one| one['alias'] }
    [kind, [space['name'], space['canonical'], *others].uniq.join(',')]
  end
  switches = query['magicwords'].select { |word| SWITCHES.include?(word['name']) }.to_h do |word|
    [word['name'].to_sym, word['aliases'].first.delete_prefix('__').delete_suffix('__')]
  end
  { namespaces: spaces, behavior_switches: switches }
end

def key(title) = title.tr('_', ' ').strip.then { |one| one[0, 1].upcase + one[1..].to_s }

# The name of a page without its namespace, as `PAGENAME` has it.
def name_of(title)
  space, colon, name = title.partition(':')
  colon.empty? || QUERY['namespaces'].values.none? { |one| one['name'] == space } ? title : name
end

start = lambda do |line|
  QUERY = line['site']['query']
  LANGUAGE = QUERY['general']['lang'].to_sym
  File.write(NAMES, JSON.generate(LANGUAGE => told(QUERY)))
  I18n.load_path << NAMES
  require 'wikicloth'
  I18n.fallbacks = Hash.new { |_, locale| [locale, :en].uniq }
  TEMPLATE = "#{QUERY['namespaces']['10']['name']}:"

  # The parser with what it asks a program for: templates, and addresses of pages and pictures.
  class Wiki < WikiCloth::Parser
    template { |name| @options[:pages][TEMPLATE + key(name)] || @options[:pages][key(name)] }
    url_for do |page|
      title = page.to_s.delete_prefix(':').tr(' ', '_')
      QUERY['general']['articlepath'].sub('$1') { title }
    end
    image_url_for { |name| "https://upload.example.org/local/7/70/#{name}" if name == EXAMPLE }
  end
end

serve(start, 'adapter') do |asked|
  wiki = Wiki.new(data: asked['text'], locale: LANGUAGE, pages: asked['pages'], noedit: true,
                  params: { 'PAGENAME' => name_of(asked['title']) })
  { html: wiki.to_html }
end

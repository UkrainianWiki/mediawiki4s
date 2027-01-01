# What the adapter and the program for WikiCloth share: lines of JSON (see ../README.md).
require 'i18n'
require 'json'

# The parser has no such call in the page, which is its answer and no fault of ours.
class NotFound < StandardError; end

$stdout.sync = true

def say(value) = puts(JSON.generate(value))

# Whether our code threw, and not the parser: the first code of a file that is not Ruby's own.
def ours?(error)
  first = (error.backtrace || []).find { |line| !line.start_with?('<internal:') }
  !error.is_a?(NotFound) && first.to_s.start_with?(__dir__ + '/') && !first.include?('/gems/')
end

# Answers each line by the block, which gets the case; `start` is told the first line.
def serve(start, us)
  start.call(JSON.parse($stdin.gets))
  say({ ready: WikiCloth::VERSION })
  while (line = $stdin.gets)
    asked = JSON.parse(line)
    begin
      say({ id: asked['id'], **yield(asked) })
    rescue StandardError, SystemStackError => error
      warn error.full_message(highlight: false)
      told = { id: asked['id'], failed: "#{error.class}: #{error.message[0, 200]}" }
      say(ours?(error) ? { **told, by: us } : told)
    end
  end
end

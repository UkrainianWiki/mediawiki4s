using System.Diagnostics;
using System.Reflection;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using MwParserFromScratch;
using MwParserFromScratch.Nodes;

namespace Asked;

/// <summary>The parser has no such call in the page, which is no fault of ours.</summary>
public class NotFoundException() : Exception("the parser found no such call");

/// <summary>What the adapter and the program share: lines of JSON in and out, as ../README.md has
/// them, and the tags whose text is read too.</summary>
public static class Lines
{
    static readonly Assembly Parser = typeof(WikitextParser).Assembly;

    /// <summary>The tags of extensions and of the preprocessor whose text is wikitext again: the
    /// parser gives it as it is written, and is asked for it once more.</summary>
    static readonly HashSet<string> OfWikitext = new(StringComparer.OrdinalIgnoreCase)
    {
        "includeonly", "indicator", "noinclude", "onlyinclude", "poem", "ref", "references",
    };

    public static bool HasWikitext(ParserTag tag) =>
        tag.Content != null && OfWikitext.Contains(tag.Name);

    static string Version
    {
        get
        {
            var version = Parser.GetCustomAttribute<AssemblyInformationalVersionAttribute>()!;
            return version.InformationalVersion.Split('+')[0] + "-43d4b97";
        }
    }

    /// <summary>Whether our code threw, and not the parser.</summary>
    static bool IsOurs(Exception error)
    {
        var first = new StackTrace(error).GetFrames()
            .Select(one => one.GetMethod()?.Module.Assembly)
            .FirstOrDefault(one => one == Parser || one?.GetReferencedAssemblies()
                .Any(other => other.Name == Parser.GetName().Name) == true);
        return error is not NotFoundException && first != Parser;
    }

    /// <summary>Answers each line by `answer`, which adds to what is said; `start` is told the
    /// first line.</summary>
    public static void Serve(
        Action<JsonNode> start, Action<JsonNode, JsonObject> answer, string us)
    {
        var utf8 = new UTF8Encoding(false);
        using var lines = new StreamReader(Console.OpenStandardInput(), utf8);
        using var output = new StreamWriter(Console.OpenStandardOutput(), utf8);
        output.AutoFlush = true;
        start(JsonNode.Parse(lines.ReadLine()!)!);
        output.WriteLine(new JsonObject { ["ready"] = Version }.ToJsonString());
        while (lines.ReadLine() is { } line)
        {
            var asked = JsonNode.Parse(line)!;
            var id = (string)asked["id"]!;
            var said = new JsonObject { ["id"] = id };
            try
            {
                answer(asked, said);
            }
            catch (Exception error)
            {
                Console.Error.WriteLine(error);
                said = new JsonObject
                {
                    ["id"] = id, ["failed"] = $"{error.GetType().Name}: {error.Message}",
                };
                if (IsOurs(error))
                {
                    said["by"] = us;
                }
            }
            output.WriteLine(said.ToJsonString());
        }
    }
}

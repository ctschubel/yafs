-- Recognize one insertion, deletion, substitution, or adjacent transposition.
-- Compare characters rather than bytes so that non-ASCII letters count once.
CREATE FUNCTION yafs_within_one_edit(term text, word text)
RETURNS boolean
LANGUAGE plpgsql
IMMUTABLE STRICT PARALLEL SAFE
AS $$
DECLARE
    term_length integer := char_length(term);
    word_length integer := char_length(word);
    term_chars text[];
    word_chars text[];
    i integer := 1;
BEGIN
    IF abs(term_length - word_length) > 1 THEN
        RETURN false;
    END IF;

    term_chars := string_to_array(term, NULL);
    word_chars := string_to_array(word, NULL);
    WHILE i <= least(term_length, word_length) AND term_chars[i] COLLATE "C" = word_chars[i] LOOP
        i := i + 1;
    END LOOP;

    -- At the first difference, skip one character in the longer word, replace
    -- one character, or check a pair for transposition. The remaining suffixes
    -- must be identical.
    IF term_length > word_length THEN
        RETURN substr(term, i + 1) COLLATE "C" = substr(word, i);
    ELSIF word_length > term_length THEN
        RETURN substr(term, i) COLLATE "C" = substr(word, i + 1);
    END IF;

    RETURN substr(term, i + 1) COLLATE "C" = substr(word, i + 1)
           OR (i < term_length
               AND term_chars[i] COLLATE "C" = word_chars[i + 1]
               AND term_chars[i + 1] COLLATE "C" = word_chars[i]
               AND substr(term, i + 2) COLLATE "C" = substr(word, i + 2));
END;
$$;
